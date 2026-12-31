# Hoofdstuk 1: Snelstart & eerste training

[Deutsch](../de/01-quick-start.md) | [English](../en/01-quick-start.md) | [Español](../es/01-quick-start.md) | [Français](../fr/01-quick-start.md) | [Italiano](../it/01-quick-start.md) | [日本語](../ja/01-quick-start.md) | [Nederlands](../nl/01-quick-start.md) | [Polski](../pl/01-quick-start.md) | [Português](../pt/01-quick-start.md)

<a id="quick-start-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.1 Het tabblad Start & sportselectie

Wanneer je **aTrainingTracker** opent, begin je direct op het tabblad **Start** – klaar om meteen met alleen je smartphone te vertrekken, of met gekoppelde sensoren te trainen van je eerste 5 km tot een marathon of Ironman:

- **Sensorstatusbalk (helemaal bovenaan)**: Toont in één oogopslag welke interne en externe sensoren actief zijn (trainingstijd, GPS, hoogte, opslag en – zodra verbonden – snelheid, cadans, hartslag en vermogen).
- **Favoriete locaties**: Start je op een opgeslagen referentiepunt (bijv. *'Thuis gedetecteerd'*), dan kalibreert de app de barometrische hoogtemeter automatisch op de opgeslagen hoogte.
- **Sensoren zoeken (`Zoeken`)**: Zodra je gekoppelde ANT+- of Bluetooth LE-sensoren hebt, zoekt de app er bij het openen automatisch naar. Met **Zoeken** start je op elk moment een nieuwe zoekronde.
- **Training starten**: Een tik op de grote blauwe **Play-knop** start je training.
  - *Machtigingen:* Bij de allereerste start vraagt de app stap voor stap de benodigde toestemmingen: **Locatie** (voor GPS-tracks), **Meldingen** (voor de lopende status), **Apparaten in de buurt / Bluetooth** (indien BLE-sensoren gekoppeld zijn), **Locatie op achtergrond ("Altijd toestaan")** en uitzondering van **Batterijoptimalisatie** zodat Android lange ritten met uitgeschakeld scherm niet stopt.
- **Sporttypes (`Hardlopen`, `Fietsen`, `Overig`)**: Zolang alleen GPS of een hartslagband actief is, staat de selectie op *Overig*. Zodra een fietssensor (snelheid, cadans of vermogensmeter) verbindt, schakelt de app automatisch naar **Fietsen**; bij een loopsensor naar **Hardlopen**. Je kunt de sport ook altijd handmatig kiezen.
- **Route selecteren (onderaan)**: Laad optioneel een GPX-route uit een bestand of je geschiedenis voor kaart- en hoogteprofielnavigatie.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_control_tracking.png"><img src="../img/01_control_tracking.png" width="240" alt="Tabblad Start & sportselectie" /></a>
  <br/><sub><em>Het tabblad Start vóór aanvang van de training</em></sub>
</td>
</tr>
</table>

---

<a id="live-cockpit-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.2 De live-cockpit & directe start

Veeg naar links (of tik bovenaan op **Standaard**, **Vermogen**, **Kaart** of **Ronden**) om naar de live telemetrieweergaven te gaan:

- **Overzichtelijke tegels met live sparklines**: Toont actieve tijd, afstand, tijdstip, snelheid, cadans, hartslag en vermogen – voorzien van 5-minuten grafiekjes (*sparklines*) en gekleurde zonebalken.
- **Direct starten vanuit de cockpit**: Zit je al in de cockpit voordat de opname loopt, dan verschijnt bovenaan een compacte balk **Niet gestart** met een directe **Start**-knop zodat je niet eerst terug hoeft naar *Start*.
- **Radar-overlay, achterlicht & fietsbel**: Aan de schermrand toont de optionele radar-overlay naderende voertuigen. Onderaan blijven de **snelschakelaar voor het radar-achterlicht** (bij gekoppelde radarlamp) en de oranje **belknop** altijd binnen handbereik (kort tikken voor één beltoon, ingedrukt houden voor continu bellen).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_cockpit_standard.png"><img src="../img/01_cockpit_standard.png" width="240" alt="Standaard live-cockpit" /></a>
  <br/><sub><em>Actieve live-cockpit met zonebalken, sparklines, radar & fietsbel</em></sub>
</td>
</tr>
</table>

---

<a id="starting-and-pausing-workouts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.3 Automatisch pauzeren, handmatig pauzeren & stoppen

Onderweg regelt **aTrainingTracker** verkeerslichten en pauzes vanzelf:

- **Automatisch pauzeren (`Automatisch pauzeren`)**: Zodra je stopt en je snelheid onder de ingestelde drempel zakt, schakelt de app naar **Automatisch pauzeren** en stopt de actieve trainingstijd. In de cockpit verschijnt een gele balk – wil je stilstaand toch blijven opnemen, tik dan op **Nu hervatten**.
- **Handmatig pauzeren**: Om de opname zelf te onderbreken, ga je naar het eerste tabblad helemaal links (tijdens het sporten **Training** genoemd) en tik je op het grote **Pauze**-symbool.
- **Hervatten of stoppen (`Stop`)**: Zodra de training gepauzeerd is, heet het eerste tabblad **Pauze** en toont het twee grote knoppen naast elkaar:
  - **Hervatten (Play)**: Hervat de opname.
  - **Stop (Vierkant)**: Beëindigt de training, slaat de sessie direct op in de lokale SQLite-database en start afhankelijk van je instellingen de automatische export.
- **Live sensorstatus & segmenten**: Zelfs tijdens een pauze toont het tabblad *Pauze* overzichtelijk je verbonden sensoren en hoogtekalibratie; onderweg schuiven naderende Strava Live Segmenten bovendien automatisch onderin de cockpit omhoog (zie hoofdstuk 5.3).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_auto_paused.png"><img src="../img/01_auto_paused.png" width="240" alt="Automatisch pauzeren & Live Segment" /></a>
  <br/><sub><em>Balk voor automatisch pauzeren & live segment in de cockpit</em></sub>
</td>
</tr>
</table>

---

[Volgend hoofdstuk: Sensoren & hardware](02-sensors-dual-protocol.md) | [Terug naar het overzicht](index.md)
