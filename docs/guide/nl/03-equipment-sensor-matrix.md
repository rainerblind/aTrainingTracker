# Hoofdstuk 3: Uitrusting & sensormatrix

[Deutsch](../de/03-equipment-sensor-matrix.md) | [English](../en/03-equipment-sensor-matrix.md) | [Español](../es/03-equipment-sensor-matrix.md) | [Français](../fr/03-equipment-sensor-matrix.md) | [Italiano](../it/03-equipment-sensor-matrix.md) | [日本語](../ja/03-equipment-sensor-matrix.md) | [Nederlands](../nl/03-equipment-sensor-matrix.md) | [Polski](../pl/03-equipment-sensor-matrix.md) | [Português](../pt/03-equipment-sensor-matrix.md)

<a id="equipment-management"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.1 Fietsen en hardloopschoenen beheren

Voor sporters met meerdere fietsen (racefiets, gravelbike, MTB, tijdritfiets) of verschillende hardloopschoenen biedt **aTrainingTracker** centraal materiaalbeheer onder **Uitrusting** (*Fietsen & schoenen*):

- **Fietsen**: Leg elke fiets vast met een eigen naam, gekoppelde sporten (bijv. *Fietsen*, *MTB*, *Time Trial*), optioneel Strava-materiaal-ID en vast toegewezen sensoren.
- **Hardloopschoenen (*Schoenen*)**: Beheer al je loopschoenen per model en discipline.
- **Volledige historie**: De app houdt automatisch totale afstand, actieve tijd, hoogtemeters, aantal trainingen en data van eerste en laatste gebruik bij.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_bikes.png"><img src="../img/03_equipment_bikes.png" width="240" alt="Fietsbeheer in de garage" /></a>
  <br/><sub><em>Overzicht van fietsen met totaal aantal kilometers en uren</em></sub>
</td>
</tr>
</table>

---

<a id="sensor-to-gear-matrix"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.2 De sensormatrix voor uitrusting

Heb je vaste vermogensmeters of snelheidssensoren op specifieke fietsen gemonteerd, dan hoef je vóór een rit niets handmatig om te schakelen:

- **Automatische herkenning**: Koppel sensoren vast aan een fiets of paar schoenen (via de sensorinstellingen of direct in de **Sensormatrix**). Zodra **aTrainingTracker** signaal van die sensor ontvangt, kiest de app automatisch het bijbehorende materiaal.
- **Geen verkeerde boekingen**: Voorkomt dat MTB-kilometers per ongeluk op je racefiets of wegschoenen terechtkomen.
- **Strava-synchronisatie**: Bij automatisch uploaden worden trainingen direct aan het juiste materiaal op Strava gekoppeld.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_shoes.png"><img src="../img/03_equipment_shoes.png" width="240" alt="Hardloopschoenen & sporttoewijzing" /></a>
  <br/><sub><em>Schoenbeheer & toewijzing van sportdisciplines</em></sub>
</td>
</tr>
</table>

---

<a id="wheel-sensors-guidance"></a>

## 3.3 Waarom 1 of 2 wielsensoren naast GPS?

Moderne smartphones hebben GPS, maar satellietsignalen hebben last van filtervertraging, bladerdek en reflecties. Fysieke wielsnelheidssensoren (via ANT+ of Bluetooth LE) bieden duidelijke voordelen:

- **1 wielsensor + GPS**:
  - **Vertragingsvrije snelheid**: Directe snelheidsweergave bij aanzetten en sprinten zonder GPS-afvlakking.
  - **Gegist bestek (Dead Reckoning)**: Exacte snelheid en afstand onder dicht bladerdek, in tunnels, hoogbouw en haarspeldbochten.
  - **Nauwkeurig hellingspercentage (%)**: De combinatie van directe wielsnelheid en barometrische hoogte geeft een strakke, responsieve helling in realtime.
- **2 wielsensoren (voor- + achterwiel) + GPS**:
  - **Indirecte bandenspanningscontrole (iTPMS)**: Dalende spanning verkleint de effectieve rolstraal, waardoor dat wiel relatief sneller draait. Door wielomwentelingen voor vs. achter over een venster van 150–250 m te vergelijken, signaleert de app langzaam leeglopende banden vroegtijdig (met onderscheid tussen voor- en achterwiel).
  - **Onafhankelijke omtrekkalibratie**: GPS kalibreert beide wielen automatisch afzonderlijk onder reële belasting.
  - **Multisensor-odometriefusie**: Redundante meting garandeert volledige afstandregistratie bij tijdelijke batterij- of verbindingsdipjes.
- **Positiebadges in de matrix**: In de Sensormatrix krijgen wielsensoren een compacte positiebadge (**V** voor Voorwiel, **A** voor Achterwiel). Tik op de cel om te wijzigen of los te koppelen; ingebouwde regels voorkomen dubbele toewijzingen op dezelfde fiets.

---

[Vorig hoofdstuk: Sensoren & hardware](02-sensors-dual-protocol.md) | [Volgend hoofdstuk: Live-cockpit & tabbladen](04-live-cockpit-tabs.md) | [Terug naar het overzicht](index.md)
