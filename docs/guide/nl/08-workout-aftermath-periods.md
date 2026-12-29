# Hoofdstuk 8: Workout-nabewerking, Perioden 2.0 & jaarstatistieken

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 Uitgebreide analyse achteraf, headeracties & radarverkeer

Na het opslaan van je training opent de uitgebreide nabewerking met configureerbare tabbladen (**Overzicht**, **Kaart & grafieken**, **Zones**, plus *Vermogenscurve* en *Pauzes* indien van toepassing):

- **Geüniformeerde headeracties**: Rechtsboven scheidt een fijne lijn de globale weergave-instelling (**`[Tune]`** – *Weergave en tabbladen (alle trainingen)*) van acties voor deze training (**`[⇄]`** *Favoriete route wijzigen*, **`[Edit]`** *Deze training bewerken*, **`[Share]`** *Deze training delen*).
- **Overzicht & kernstatistieken**: Actieve/totale duur, afstand, hoogtemeters, WP/RI/Load/VI, EF & Pw:Hr, W'-batterij, materiaal en notities in één oogopslag.
- **Radar verkeersoverzicht (`RadarTrafficSummaryCard`)**: Bij ritten met fietsradar toont een aparte kaart het aantal inhalende voertuigen, verkeersdichtheid (*vtg/km* & *vtg/u*), maximale naderings- en voertuigsnelheid, gevaarlijke inhalers en (bij V2-radars) minimale inhaalafstand, krappe inhaalacties en aandeel zwaar verkeer – inclusief markeringen op de kaart.
- **ERTS-afvlakking na training**: Ingeschakeld via *Expertinstellingen → Sensoren & gps*, past de app na opslaan automatisch tweezijdige **Extended Rauch-Tung-Striebel (ERTS)**-afvlakking toe op GPS-spoor en hoogteprofiel zonder faseverschuiving.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_workout_detail.png"><img src="../img/08_workout_detail.png" width="240" alt="Trainingsoverzicht met headericonen & Radar verkeersoverzicht" /></a>
  <br/><sub><em>Tabblad Overzicht met headeracties, kernmetrieken & Radar verkeersoverzicht</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 DFA α1-analyse & zwem-nabewerking

Voor sessies met een HRV-borstband of zwemregistratie biedt **aTrainingTracker** gespecialiseerde analysekaarten:

- **3-zone DFA α1-grafiek (omgekeerde Y-as)**: In de grafiekstapel wordt **DFA α1** weergegeven over `[0,2 – 1,4]` met gekleurde zonebanden (groen/oranje/rood) en een **omgekeerde Y-as** – lagere α1-waarden (hogere belasting) stijgen dus net als hartslag en vermogen intuïtief omhoog.
- **DFA α1 spreidingsdiagram & drempels**: **DFA α1 Aërobe drempelwaardedynamiek** zet α1 uit tegen hartslag, vermogen of tempo met lineaire regressie en `T1`/`T2`-kruisdraden, aangevuld met betrouwbaarheidsgecheckte **HRVT1 / HRVT2-schattingen** en **Autonome belastbaarheid** (DFA α1-drift tussen begin en eind).
- **Zwem-nabewerking (`SwimmingSection` & `SwimWorkoutAdjustCard`)**:
  - Activeer sporttype *Zwemmen* en je standaard badlengte (`25 m`, `50 m`, `25 yd` of *Aangepast*) in *Expertinstellingen → Zwemmen & Bad*.
  - Na een zwembadsessie (bijv. gesynchroniseerd vanaf *Polar Verity Sense*) pas je in de trainingsdetails via de kaart **Zweminstellingen** direct de badlengte aan of corrigeer je het aantal banen met **`+`/`-`** – totaalafstand en zwemtempo worden direct opnieuw berekend.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_hrv_dfa_aftermath.png"><img src="../img/08_hrv_dfa_aftermath.png" width="240" alt="DFA α1-grafiek met omgekeerde Y-as & spreidingsdiagram" /></a>
  <br/><sub><em>3-zone DFA α1-tijdreeks (omgekeerde Y-as) & drempel-spreidingsdiagram</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 Perioden 2.0: week-, maand- & jaaroverzichten

Om je trainingscycli en seizoensopbouw over weken en maanden te overzien:

- **Kalenderaggregatie**: Schakel vloeiend tussen *Dagen*, *Weken*, *Maanden* en *Jaren* in **Perioden**.
- **Week- & maandkaarten**:
  - Tonen totalen voor duur, afstand en hoogtemeters inclusief dagelijkse balkjes.
  - De langste training van de periode wordt uitgelicht met routekaart en kerngegevens.
- **Sportfilter**: Filter op fietsen, hardlopen of overige sporten om trainingsvolumes per discipline te bekijken.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_periods_screen.png"><img src="../img/08_periods_screen.png" width="240" alt="Perioden 2.0 weekoverzicht" /></a>
  <br/><sub><em>Weekoverzicht met staafdiagram & routekaart</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 Jaaractiviteitenraster (*Jaarlijkse activiteit*)

In de jaarweergave brengt het raster **Jaarlijkse activiteit** elke dag van het kalenderjaar in beeld:

- **Kleurcodering per sport**:
  - De vakjes krijgen de kleur van je hoofdsport die dag: **Blauw** voor fietsen, **Oranje** voor hardlopen en **Turkoois** voor andere activiteiten.
- **4 kwartiel-intensiteitsniveaus**:
  - De kleurverzadiging weerspiegelt de belasting (van licht pastel tot diep verzadigd).
- **Doorlopende motivatie**: Stimuleert regelmaat en maakt trainingsblokken en rustperiodes direct zichtbaar.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_yearly_activity_grid.png"><img src="../img/08_yearly_activity_grid.png" width="240" alt="Jaaractiviteitenraster" /></a>
  <br/><sub><em>Jaarraster met 4-traps kleurcodering per sport</em></sub>
</td>
</tr>
</table>

---

[Vorig hoofdstuk: Fysiologie & zones](07-physiology-training-zones.md) | [Volgend hoofdstuk: Gegevenssoevereiniteit & export](09-export-cloud-sync.md) | [Terug naar het overzicht](index.md)
