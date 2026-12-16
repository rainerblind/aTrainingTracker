# Hoofdstuk 2: Sensoren, apparaten & dual-protocol hardware (BLE & ANT+)

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Bluetooth LE- en ANT+-sensoren koppelen

**aTrainingTracker** beschikt over een veelzijdige multi-protocol engine om gelijktijdig Bluetooth Low Energy (BLE) en native ANT+-sensoren te verbinden:

- **Ondersteunde profielen**:
  - Hartslagbanden en optische sensoren (BLE Heart Rate & ANT+ HRM, incl. RR-intervallen voor HRV / DFA α1)
  - Fietsvermogensmeters (BLE Cycling Power & ANT+ PWR, inclusief links/rechts-balans)
  - Cadans- & snelheidssensoren (BLE CSC & ANT+ BSC)
  - Fietsradar & slimme achterlichten (BLE V1/V2 & ANT+ `0x28`/`0x23`)
  - Running Dynamics & footpods (BLE RSC & ANT+ Stride), temperatuursensoren en BLE iTPMS-bandenspanningssensoren
- **Zoeken & beheren**:
  Open **Alle sensoren** in het menu (tabbladen *Verbonden* / *Gekoppeld* / *Bekend*). De app zoekt automatisch naar actieve zenders in bereik en probeert verloren sensoren indien nodig periodiek opnieuw te verbinden. Met de schakelaar verbind of verbreek je individuele sensoren moeiteloos; via `+` voeg je nieuwe apparaten toe.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_sensor_pairing.png"><img src="../img/02_sensor_pairing.png" width="240" alt="Sensor-koppeling & overzicht" /></a>
  <br/><sub><em>Overzicht van alle bekende en gekoppelde sensoren</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 Smartphonesensoren, barometrische kalibratie & Open-Meteo DEM

Zuivere GPS-hoogtemetingen zijn gevoelig voor atmosferische en geometrische afwijkingen ($\pm 15\text{--}30\text{ m}$). Heeft je smartphone een barometer, dan combineert **aTrainingTracker** deze nauwkeurige druksensor met topografische terreindata:

- **Favoriete locaties**: Leg vaste referentiepunten vast (zoals thuis of het startpunt van je vaste ronde) met bekende hoogte. In het overzicht krijgen ze vergrote **175×120 dp kaartvoorbeelden**. Zodra je daar een training start, kalibreert de app de barometrische hoogtemeter automatisch zonder begindrift.
- **Handmatige kalibratie**: Open op elk moment **Hoogte kalibreren** via het menu of het hoogtesymbool, vul de actuele referentiehoogte in en sla de plek desgewenst direct op als favoriete locatie.
- **Open-Meteo DEM & back-upbronnen**: Naast barometer, GPS en Google Fused Location vergelijkt de bron *Topografische hoogte (DEM)* jouw positie met lokaal gecachte routehoogtemodellen of online **Open-Meteo** DEM-gegevens.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_altitude_calibration.png"><img src="../img/02_altitude_calibration.png" width="240" alt="Barometrische hoogtekalibratie" /></a>
  <br/><sub><em>Dialoog voor handmatige en locatiegebaseerde hoogtekalibratie</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 Sensorprioriteit, failover & batterijstatus

Wanneer meerdere sensoren dezelfde waarde leveren (bijv. vermogen via BLE en ANT+, of snelheid via wielsensor vs. GPS):

1. **Hardwaresensor gaat vóór GPS**: Directe wielomwentelingen via een wielsensor krijgen altijd voorrang op GPS-snelheid (onmisbaar in tunnels en dichte bossen), met optionele automatische wielomtrek-kalibratie via GNSS.
2. **Naadloze failover**: Valt een radiosignaal tijdelijk weg, dan neemt het alternatieve protocol, **ATT-Fused** of interne GPS het direct zonder gaten over.
3. **Dual-protocol overzicht & batterijstatus**: In **Alle sensoren** herken je in één oogopslag BLE-sensoren (blauwe badges, bijv. *Assioma Duo*, *Garmin Varia RTL515*, *Polar H10*), native ANT+-sensoren (zwarte badges, bijv. *Magene S3+*) en interne/fusiesensoren (*ATT-Fused*) met batterijpercentage en laatst geziene tijdstip.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_dual_protocol.png"><img src="../img/02_dual_protocol.png" width="240" alt="Dual-protocol sensorlijst & batterijbewaking" /></a>
  <br/><sub><em>BLE- & ANT+-sensoren, ATT-Fused, radar & batterijstatus</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 Fietsradar & slim achterlicht (BLE V1/V2 & ANT+)

Vanaf versie 5.0.0 biedt **aTrainingTracker** volledige ondersteuning voor achteruitkijkende fietsradars en slimme achterlichten (bijv. Garmin Varia, Magene, Bryton, Wahoo):

- **Dual-protocol verbinding**: Verbindt radars zowel via **Bluetooth LE** (V1- en 2D **V2**-telemetrie met voertuiggrootte en zijdelingse inhaalafstand, inclusief directe Bluetooth-koppelingshint als een V2-radar in V1-modus draait) als native via **ANT+** (Bike Radar-profiel `0x28` en bijbehorend lichtprofiel `0x23`).
- **Visuele radar-overlay (`RadarEdgeOverlay`)**:
  - **Compacte balk**: Smalle zijbalk links of rechts langs de schermrand met gekleurde voertuigstippen per dreigingsniveau.
  - **Smart Overlay**: Toont voertuigen langs de rand bij 1D-radars en over de volledige 2D-rijstrookbreedte bij V2-radars – naar keuze als **Compacte badge** of in **Bovenaanzicht** met silhouetten (licht voertuig, auto, vrachtwagen/bus), afstand en naderingssnelheid.
  - **Weergave bij vrije weg**: Instelbaar als *Smalle balk*, *Alleen badge* of *Autom. verbergen (3s)*.
- **Audio-, trilwaarschuwingen & snel snoozen**:
  - Instelbare waarschuwingsmodi (*Alle*, *Nadering*, *Alleen snel ≥ 30 km/u*, *Gedempt*), optionele **3D-stereogeluidspil** in hoofdtelefoons (rechts/links rijden, rijstrookwissel-klik, snelheidsafhankelijke toonhoogte), luidsprekerversterking en haptische trilling.
  - **Radar-audio snoozen**: Demp meldingen vanuit het snelmenu voor *15 min*, *30 min*, *Alleen hoge dreiging* of *Dempen voor rest van rit*. **Pelotonmodus audiosynchronisatie** en de **Slimme stadsverkeersfilter** onderdrukken herhaalde piepjes in groepsritten of stadsverkeer.
- **Achterlicht- & remlichtregeling**:
  - Open **Radar-achterlicht** om te kiezen tussen *Handmatig*, *Vaste modus* (automatisch aan/uit bij start en stop van de training) en *Automatisch* (past zich aan daglicht, tunnels, schemering en verkeer aan), plus de lichtmodi *Uit (Alleen radar)*, *Continu*, *Peloton*, *Dagknipperen* en *Nachtknipperen*.
  - **StVZO-modus**: Verbergt knippermodi automatisch op StVZO-conforme lampen.
  - **Vertragingsremlicht**: Laat het achterlicht 2,0 s feller branden bij krachtig afremmen via smartphone-IMU/GPS (automatisch overgeslagen bij radars met eigen remsensor zoals RearVue 820).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_radar_light_sheet.png"><img src="../img/02_radar_light_sheet.png" width="240" alt="Radar Smart Overlay & achterlichtbediening" /></a>
  <br/><sub><em>2D Radar Smart Overlay met achterlicht- & snooze-paneel</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Polar H10 & Verity Sense ecosysteem

Voor **Polar H10** (ECG-borstband) en **Polar Verity Sense** (optische armband/zwemsensor) biedt **aTrainingTracker** diepe native integratie (Android 13+ voor offline geheugen en live-IMU):

- **Offline flash-back-up & automatische aanvulling**: Schakel **Reserve-opname** in de sensorinstellingen in om direct op het interne flashgeheugen op te slaan (HF + RR-intervallen bij Polar H10; optische 1 Hz HF bij Polar Verity Sense). Na BLE-onderbrekingen of zwemsessies zonder telefoon op de kant vult de app ontbrekende stukken automatisch aan bij het stoppen; lukt directe synchronisatie niet, dan verschijnt achteraf een knop (**Nu synchroniseren**).
- **200 Hz live-IMU loopdynamiek & cadans**: Via één enkele Polar-verbinding streamt de **Polar H10** **200 Hz borstkas-acceleratie** om zonder aparte footpod live loopcadans en **Running Dynamics** (*Verticale oscillatie*, *Grondcontacttijd*, *Grondcontactbalans L/R*, *Staplengte* en *Verticale ratio*) te berekenen. De **Polar Verity Sense** levert in de blauwe sensormodus via live-IMU (ACC/GYRO) armcadans.
- **Polar Verity Sense zwemmodus**: Neem zwembadsessies direct op in de zwemmodus van de Verity Sense. Druk na het zwemmen op de sensorknop om terug te keren naar de blauwe LED en synchroniseer hartslag en keertijden direct naar je zwemtraining (zie ook hoofdstuk 8.2).

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 ATT-Fused 3D-odometrie & barometrische EKF

De virtuele 3D-sensor **ATT-Fused** combineert horizontale odometrie en verticale hoogte-/hellingsfusie in één flexibel instelbare bron:

- **Positie- & snelheidsfusie (5-toestands EKF)**: Combineert **GNSS-posities**, gekoppelde **wielsensoren** (inclusief continue **wielomtrek-autokalibratie** via GNSS) en de **3D-gyroscoop** van je telefoon zodat de meting in tunnels, smalle straten en bossen zonder hiaten doorloopt.
- **Hoogte- & hellingsfusie (Verticaal Kalman-filter)**: Mengt **Barometrische hoogte**, **Topografische hoogte (DEM)** (lokale routecache & Open-Meteo), **GPS-hoogte** voor langetermijn-driftcorrectie en **snelheidskoppeling** (stilstandsfix en $\mathrm{d}h = g \cdot \mathrm{d}s$), waardoor spookhoogtemeters bij stilstand verdwijnen en het hellingspercentage direct reageert.
- **Fijnregeling**: Tik in **Alle sensoren** op **ATT-Fused** om *Positie- & snelheidsfusie* en *Hoogte- & hellingsfusie* en iedere losse invoersensor afzonderlijk in of uit te schakelen.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_att_fused_config.png"><img src="../img/02_att_fused_config.png" width="240" alt="ATT-Fused 3D-configuratie" /></a>
  <br/><sub><em>Configuratie van ATT-Fused (Positie, snelheid, hoogte & helling)</em></sub>
</td>
</tr>
</table>

---

[Vorig hoofdstuk: Snelstart](01-quick-start.md) | [Volgend hoofdstuk: Uitrusting & sensormatrix](03-equipment-sensor-matrix.md) | [Terug naar het overzicht](index.md)
