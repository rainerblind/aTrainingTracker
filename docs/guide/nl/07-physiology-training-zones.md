# Hoofdstuk 7: Fysiologie, trainingszones & prestatieanalyse

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 Coggan 7-zones model, FTP, CP & W'

Wetenschappelijk onderbouwde trainingssturing vraagt om nauwkeurige fysiologische drempels. Onder **Profiel & zones** (bij **Conditie & fysiologie**) stel je jouw vermogens- en hartslagzones persoonlijk in:

- **Functioneel drempelvermogen (FTP)**: Basis voor de 7 Coggan-vermogenszones (van *Z1 Herstel* via *Z4 Drempel* tot *Z6/Z7 Anaerobe capaciteit*).
- **Critical Power (CP) & Anaerobe werkcapaciteit (W')**:
  - `CP`: Duurzaam vol te houden aerobe vermogensgrens in watt.
  - `W'`: Je eindige anaerobe energiereserve boven CP in kilojoule (kJ).
  - **Ingebouwde 2-punts CP- & W'-calculator**: Vul twee maximale all-out inspanningen in om CP en W' exact te laten berekenen.
- **Hartslagzones**: Automatische zoneberekening volgens Karvonen op basis van rust- en maximale hartslag.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_training_zones.png"><img src="../img/07_training_zones.png" width="240" alt="Coggan 7-zones vermogensmodel" /></a>
  <br/><sub><em>Coggan-vermogenszones instellen in Profiel & zones</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 Wetenschappelijke prestatiemetrieken & zonehistogrammen

Tijdens en na je training berekent **aTrainingTracker** moderne inspanningsfysiologische kengetallen en gedetailleerde verdelingshistogrammen:

- **Gewogen vermogen ($\text{WP}$)**: Gewogen wattage dat de fysiologische belasting van wisselende intensiteiten (aanzetten, klimmen, dalen) realistisch weergeeft.
- **Relatieve intensiteit ($\text{RI}$)**: Verhouding tussen WP en je actuele FTP ($\text{RI} = \text{WP} / \text{FTP}$).
- **Trainingsbelasting ($\text{Load}$)**: Maat voor de totale fysiologische dosis van de training:
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Skiba anaerobe batterij ($W'_{\text{bal}}$)**: Toont realtime hoeveel kilojoule van je anaerobe reserve nog beschikbaar is en hoe snel die onder CP herlaadt.
- **Efficiëntiefactor ($\text{EF}$) & aerobe ontkoppeling ($\text{Pw:Hr}$)**: Verhouding tussen vermogen en hartslag. Een drift van $\text{Pw:Hr} > 5\%$ wijst op cardiovasculaire vermoeidheid.
- **Vermogens- & HF-histogrammen**: Op het tabblad **Zones** schakel je op elk moment tussen *Balk*, *Kolommen* en gedetailleerd *Histogram* om de exacte tijdsverdeling over je zones te zien.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_power_distribution.png"><img src="../img/07_power_distribution.png" width="240" alt="Vermogens- en hartslagverdeling" /></a>
  <br/><sub><em>Hartslag- & vermogenszonehistogrammen op het tabblad Zones</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 Trainingsbelasting & vorm (Training Load & Form)

De geïntegreerde module **Trainingsbelasting & vorm** visualiseert je langetermijn-vormopbouw volgens het impuls-responsmodel van Banister:

- **Conditie (42d)**: Exponentieel afgevlakte trainingsbelasting over de laatste 42 dagen (blauwe lijn).
- **Vermoeidheid (7d)**: Korte-termijn belasting van de afgelopen 7 dagen (roze lijn).
- **Vorm (balans)**: Verschil tussen conditie en vermoeidheid ($\text{Form} = \text{Fitness} - \text{Fatigue}$, oranje lijn). Een positieve waarde duidt op optimale wedstrijdvorm.
- **Belastingsverhouding (ACWR)** & **7-daags stijgingstempo**: Beschermen tegen overtraining en sturen je tapering richting je hoofddoel.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_telemetry_charts.png"><img src="../img/07_telemetry_charts.png" width="240" alt="Trainingsbelasting & vorm" /></a>
  <br/><sub><em>Verloopcurven voor Conditie, Vermoeidheid en Vorm</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 HRV, live DFA α1 & ochtendgereedheid

Vanaf versie 5.0.0 biedt **aTrainingTracker** een complete hartslagvariabiliteit-suite voor aerobe drempelsturing en dagelijkse hersteldiagnostiek:

- **Beat-to-beat RR-interval streaming**: Aanbevolen wordt een ongefilterde ECG-borstband (bijv. *Polar H10*, *Polar H9*, *Garmin HRM-Dual / Pro / Pro Plus*). Sensoren met interne firmware-afvlakking worden automatisch herkend met een waarschuwing.
- **Live cockpit-tegels (`DFA α1`, `rMSSD`, `SDNN`, `Art. %`)**:
  - **DFA α1** wordt berekend over een schuivend venster van 2 minuten (elke 5 s bijgewerkt), **rMSSD** over 60 seconden.
  - De **3-zonebalk** toont in één oogopslag je autonome belasting: **Aerobe Basis > 0,75** (groen, Zone 2), **Drempelovergang 0,50–0,75** (oranje, Zone 3) en **Hoge Intensiteit / Anaeroob < 0,50** (rood, Zone 4).
  - De instelbare artefactgrens (standaard `5,0 %`, instelbaar `3,0 %–5,0 %`) filtert ruisvensters automatisch weg.
- **Tabblad HRV (DFA α1) & begeleide drempeltest**:
  - Stel in **Profiel & zones → HRV (DFA α1)** je persoonlijke drempels `T1` (`0,75`) en `T2` (`0,50`) en de weergave in.
  - Tik op **Start begeleide drempeltest** voor een **Progressieve stappentest** (stappen van 3 of 4 minuten) of een **Continue hellingtest** (MRT-aangepast) voor Fietsen (watt) of Hardlopen (tempo). Zodra DFA α1 gedurende 60 s onder `0,45` zakt, legt de test `HRVT1` en `HRVT2` submaximaal vast zonder tot uitputting te gaan.
- **Ochtend HRV-check & Health Connect**:
  - Meet bij het ontwaken 60 s of 120 s in rust (ECG-borstband of optische PPI van *Polar Verity Sense* in een aparte optische basislijn, incl. automatische verlenging bij bewegingsartefacten), optioneel gecombineerd met **Ochtendslaap & welzijn** (slaapduur, kwaliteit, energie, spiergevoel en contextlabels).
  - In **HRV-gereedheidstrend** vergelijk je je 7-daags gemiddelde met je 60-daagse SWC-corridor. Optioneel importeert de app nachtelijke rust-HRV, rusthartslag en slaap lokaal uit **Android Health Connect**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_hrv_dfa_a1.png"><img src="../img/07_hrv_dfa_a1.png" width="240" alt="HRV (DFA α1) zones & drempeltest" /></a>
  <br/><sub><em>Tabblad HRV (DFA α1) in Profiel & zones met 3-zonebalk & begeleide test</em></sub>
</td>
</tr>
</table>

---

[Vorig hoofdstuk: Favoriete routes](06-automatic-route-clustering.md) | [Volgend hoofdstuk: Workout-nabewerking & Perioden](08-workout-aftermath-periods.md) | [Terug naar het overzicht](index.md)
