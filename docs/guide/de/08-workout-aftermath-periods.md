# Kapitel 8: Workout-Auswertung, Perioden 2.0 & Jahresstatistiken

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 Detaillierte Workout-Nachbereitung, Header-Aktionen & Radar-Verkehr

Nach dem Beenden und Speichern einer Trainingseinheit öffnet sich die detaillierte Auswertung mit klaren, konfigurierbaren Reitern (**Übersicht**, **Karte & Diagramme**, **Zonen** sowie je nach Sensoren *Leistungskurve* und *Pausen*):

- **Vereinheitlichte Header-Action-Icons**: Oben rechts trennt eine feine Linie die globale Darstellungs-Konfiguration (**`[Tune]`** – *Darstellung & Tabs für alle Einheiten*) von den Aktionen für das aktuelle Workout (**`[⇄]`** Lieblingsstrecke ändern, **`[Edit]`** Einheit bearbeiten, **`[Share]`** Einheit teilen).
- **Übersicht & Leistungsmetriken**: Alle Kernstatistiken (aktive/gesamte Zeit, Distanz, Höhenmeter, WP/RI/Load/VI, EF & Pw:Hr, W'-Akku, Ausrüstung und Notizen) auf einen Blick.
- **Radar-Verkehrszusammenfassung (`RadarTrafficSummaryCard`)**: Bei Fahrten mit Fahrrad-Radar fasst eine eigene Karte die Anzahl überholender Fahrzeuge, Verkehrsdichte (*Fzg./km* & *Fzg./h*), maximales Annäherungs- und Fahrzeugtempo, gefährliche Überholungen sowie bei V2-Radaren den minimalen Seitenabstand, enge Überholungen und den Schwerlastanteil zusammen – inklusive Markierungen auf der Karte.
- **Post-Workout ERTS-Glättung**: Aktiviert in den *Experteneinstellungen → Sensoren & GPS-Filter*, wendet die App nach dem Speichern automatisch eine bidirektionale **Extended-Rauch-Tung-Striebel-Vorwärts-Rückwärts-Glättung (ERTS)** auf GPS-Trajektorie und Höhenprofil an, um Messrauschen ohne Zeitversatz zu eliminieren.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/08_workout_detail.png"><img src="../img/de/08_workout_detail.png" width="240" alt="Workout-Übersicht mit Header-Icons & Radar-Verkehrszusammenfassung" /></a>
  <br/><sub><em>Übersicht-Tab mit Header-Icons, Kernmetriken & Radar-Verkehrszusammenfassung</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 DFA-α1-Auswertung & Schwimm-Nachbereitung

Für Einheiten mit HRV-Brustgurt oder Schwimm-Aufzeichnung stellt **aTrainingTracker** spezialisierte Diagnosekarten bereit:

- **3-Zonen-DFA-α1-Verlauf (invertierte Y-Achse)**: Im Diagramm-Stack wird **DFA α1** im Bereich `[0,2 – 1,4]` mit farbcodierten Zonenbändern (Grün/Orange/Rot) und **invertierter Y-Achse** dargestellt – niedrigere α1-Werte (höhere Belastung) steigen somit wie Herzfrequenz und Leistung intuitiv nach oben.
- **DFA-α1-Scatter-Plot & Schwellenwerte**: Die Karte **DFA α1 Aerobe Schwellendynamik** plottet α1 gegen Herzfrequenz, Leistung oder Pace inklusive linearer Regression und `T1`/`T2`-Fadenkreuz. Ergänzt wird sie durch konfidenzgeprüfte **HRVT1-/HRVT2-Schwellenwerte** (mit Konsens-Abgleich zur Zonen-Aktualisierung) sowie die **Autonome Belastungsverträglichkeit** (DFA-α1-Drift zwischen Frisch- und Spätphase).
- **Schwimm-Auswertung (`SwimmingSection` & `SwimWorkoutAdjustCard`)**:
  - Aktiviere die Sportart *Schwimmen* sowie deine Standard-Bahnlänge (`25 m`, `50 m`, `25 yd` oder *Eigene*) unter *Experteneinstellungen → Schwimmen & Becken*.
  - Nach einem Becken-Workout (z. B. synchronisiert aus dem *Polar Verity Sense Schwimm-Modus*) kannst du direkt in den Workout-Details über die Karte **Schwimm-Einstellungen** die Bahnlänge umschalten und die Bahnenanzahl per **`+`/`-`** korrigieren – Gesamtdistanz und Schwimm-Pace werden sofort automatisch neu berechnet.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/08_hrv_dfa_aftermath.png"><img src="../img/de/08_hrv_dfa_aftermath.png" width="240" alt="DFA-α1-Verlauf mit invertierter Y-Achse & Scatter-Plot" /></a>
  <br/><sub><em>3-Zonen-DFA-α1-Graph (invertierte Y-Achse) & Schwellen-Scatter-Plot</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 Perioden 2.0: Wochen-, Monats- & Jahresansichten

Um deine Trainingszyklen und Saisonverläufe über Wochen und Monate hinweg zu überblicken:

- **Kalender-Aggregation**: Wechsle nahtlos zwischen Tages-, Wochen-, Monats- und Jahreskarten.
- **Wochen- & Monatskarten**:
  - Zeigt dir Summen für Trainingsdauer, Distanz und Höhenmeter inklusive Tagesbalken.
  - Die längste Einheit des Zeitraums wird mit Kartenausschnitt und Eckdaten hervorgehoben.
- **Sportart-Filter**: Filtere nach Radeln, Laufen oder anderen Sportarten, um spezifische Trainingsumfänge isoliert zu betrachten.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/08_periods_screen.png"><img src="../img/de/08_periods_screen.png" width="240" alt="Perioden 2.0 Wochenansicht" /></a>
  <br/><sub><em>Wochenansicht mit Balkendiagramm & Streckenkarte</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 Jahres-Aktivitätsgitter (*Yearly Activity Grid*)

In der Jahresansicht visualisiert das **Jahres-Aktivitätsgitter** jeden einzelnen Tag des Kalenderjahres auf einen Blick:

- **Sportart-Farbcodierung**:
  - Die Kästchen sind nach deiner Hauptsportart des jeweiligen Tages eingefärbt: **Blau** für Radeln, **Orange** für Laufen und **Türkis** für andere Aktivitäten.
- **4 Quartil-Intensitätsstufen**:
  - Die Farbsättigung spiegelt die Belastung wider (von zartem Pastell bis kräftig leuchtend).
- **Lückenlose Motivation**: Fördert die Kontinuität und macht Trainingspausen sowie Phasen intensiver Vorbereitung sofort erkennbar.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/08_yearly_activity_grid.png"><img src="../img/de/08_yearly_activity_grid.png" width="240" alt="Jahres-Aktivitätsgitter" /></a>
  <br/><sub><em>Jahresgitter mit sportartbezogener 4-Stufen-Farbcodierung</em></sub>
</td>
</tr>
</table>

---

[Vorheriges Kapitel: Physiologie & Zonen](07-physiology-training-zones.md) | [Nächstes Kapitel: Datensouveränität & Export](09-export-cloud-sync.md) | [Zurück zur Übersicht](index.md)
