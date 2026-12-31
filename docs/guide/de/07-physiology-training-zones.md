# Kapitel 7: Physiologie, Trainingszonen & Leistungsanalyse

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 Coggan 7-Zonen-Modell, FTP, CP & W'

Wissenschaftlich fundierte Trainingssteuerung erfordert präzise physiologische Schwellenwerte. Unter **Profil & Zonen** passt du deine Leistungs- und Herzfrequenzzonen individuell an:

- **Funktionelle Schwellenleistung (FTP)**: Basis für die 7 Coggan-Leistungszonen (von *Z1 Active Recovery* über *Z4 Threshold* bis *Z6/Z7 Anaerobe Kapazität*).
- **Critical Power (CP) & Anaerobe Arbeitskapazität (W')**:
  - `CP`: Dauerhafte aerobe Leistungsgrenze in Watt.
  - `W'`: Deine endliche anaerobe Energiereserve oberhalb von CP in Kilojoule (kJ).
  - **Integrierter 2-Punkt CP/W'-Schätzer**: Trage einfach zwei All-Out-Bestleistungen ein, um CP und W' mathematisch exakt berechnen zu lassen.
- **Herzfrequenzzonen**: Automatische Zonenberechnung nach Karvonen (unter Berücksichtigung von Ruhe- und Maximalpuls).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/07_training_zones.png"><img src="../img/de/07_training_zones.png" width="240" alt="Coggan 7-Zonen-Leistungsmodell" /></a>
  <br/><sub><em>Konfiguration der Coggan-Leistungszonen in Profil & Zonen</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 Wissenschaftliche Leistungsmetriken & Zonen-Histogramme

Während und nach deinen Einheiten berechnet **aTrainingTracker** modernste trainingswissenschaftliche Kennzahlen und detaillierte Verteilungs-Histogramme:

- **Gewichtete Leistung ($\text{WP}$)**: Gewichtete Wattleistung, die den physiologischen Stress ungleichmäßiger Belastungen (Antritte, Anstiege, Abfahrten) realistisch abbildet.
- **Relative Intensität ($\text{RI}$)**: Verhältnis von WP zu deiner aktuellen FTP ($\text{RI} = \text{WP} / \text{FTP}$).
- **Trainingsbelastung ($\text{Load}$)**: Maß für die physiologische Gesamtdosis der Einheit:
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Skiba Anaerober Akku ($W'_{\text{bal}}$)**: Zeigt in Echtzeit, wie viele Kilojoule deiner anaeroben Energiereserve aktuell noch verfügbar sind und wie schnell sich dein Akku bei Fahrten unterhalb von CP regeneriert.
- **Effizienzfaktor ($\text{EF}$) & Aerobe Entkopplung ($\text{Pw:Hr}$)**: Verhältnis von Leistung zu Herzfrequenz. Ein Drift von $\text{Pw:Hr} > 5\%$ signalisiert kardiovaskuläre Ermüdung.
- **Leistungs- & HF-Histogramme**: Im Reiter **Zonen** schaltest du jederzeit zwischen *Balken*, *Säulen* und hochaufgelöstem *Histogramm* um, um die genaue Zeitverteilung über deine Leistungs- und Pulsklassen abzulesen.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/07_power_distribution.png"><img src="../img/de/07_power_distribution.png" width="240" alt="Leistungs- und Herzfrequenzverteilung" /></a>
  <br/><sub><em>Herzfrequenz- & Leistungszonen-Histogramme im Zonen-Tab</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 Belastungssteuerung & Form (Training Load & Form)

Die integrierte Belastungssteuerung visualisiert deinen langfristigen Formaufbau nach dem Banister-Impuls-Reaktions-Modell:

- **Fitness (42 Tage)**: Exponentiell geglättete Trainingsbelastung der letzten 42 Tage (blaue Kurve).
- **Ermüdung (7 Tage)**: Kurzfristige Erschöpfung der vergangenen 7 Tage (pinke Kurve).
- **Form (Balance)**: Differenz zwischen Fitness und Ermüdung ($\text{Form} = \text{Fitness} - \text{Ermüdung}$, orange Kurve). Ein positiver Form-Wert signalisiert optimale Renntauglichkeit.
- **Belastungsquote (ACWR)** & **7-Tage-Steigerungsrate**: Schützen dich vor Übertraining und steuern dein Tapering gezielt zum Saisonhöhepunkt.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/07_telemetry_charts.png"><img src="../img/de/07_telemetry_charts.png" width="240" alt="Belastungssteuerung (Training Load & Form)" /></a>
  <br/><sub><em>Verlaufskurven der Belastungssteuerung (Fitness, Ermüdung, Form)</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 HRV, Live-DFA-α1 & Morning Readiness

Ab Version 5.0.0 bietet **aTrainingTracker** eine vollständige Herzfrequenzvariabilitäts-Suite für aerobe Schwellensteuerung und tägliche Erholungsdiagnostik:

- **Beat-to-Beat RR-Intervall-Streaming**: Empfohlen wird ein ungeglätteter EKG-Brustgurt (z. B. *Polar H10*, *Polar H9*, *Garmin HRM-Dual / Pro / Pro Plus*). Sensoren mit interner Firmware-Glättung erkennt die App automatisch und warnt dich vor verzerrten RR-Daten.
- **Live-Cockpit-Kacheln (`DFA α1`, `rMSSD`, `SDNN`, `Art. %`)**:
  - **DFA α1** wird gleitend über ein 2-Minuten-Fenster (alle 5 Sekunden aktualisiert) berechnet, **rMSSD** über 60 Sekunden.
  - Der **3-Zonen-Balken** zeigt dir auf einen Blick deine aktuelle vegetative Belastung: **Aerob > 0,75** (Grün, Zone 2), **Schwellenübergang 0,50–0,75** (Orange, Zone 3) und **Anaerob < 0,50** (Rot, Zone 4).
  - Die Artefaktgrenze (Standard `5,0 %`, einstellbar `3,0 %–5,0 %`) unterdrückt verrauschte Fenster automatisch.
- **HRV-Tab in `Profil & Zonen` & Geführter DFA-α1-Schwellentest**:
  - Passe im Reiter **HRV (DFA α1)** deine persönlichen Schwellen `T1` (Standard `0,75`) und `T2` (Standard `0,50`) sowie die Kacheldarstellung an.
  - Starte direkt über **Geführten Schwellentest starten** einen **Progressiven Stufentest** (3- oder 4-Minuten-Stufen) oder einen **Kontinuierlichen Rampentest** (MRT-korrigiert) für Radfahren (Watt) oder Laufen (Pace). Sobald DFA α1 für 60 s unter `0,45` fällt, meldet der Test die vollständige Erfassung von `HRVT1` und `HRVT2` – ohne Ausbelastung.
- **Morgendlicher HRV-Check & Health Connect**:
  - Miss direkt nach dem Aufwachen 60 s oder 120 s in Ruhe (EKG-Brustgurt oder *Polar Verity Sense* optisches PPI in einer separaten optischen Baseline, inkl. automatischer Verlängerung bei Bewegungsartefakten) und kombiniere die Messung optional mit **Morgenschlaf & Wohlbefinden** (Schlafdauer, Schlafqualität, Energie, Muskelgefühl, Kontext-Tags).
  - Im **HRV-Bereitschaftstrend** vergleichst du deinen 7-Tage-Schnitt gegen den 60-Tage-SWC-Korridor. Optional importiert **aTrainingTracker** nächtliche Ruhe-HRV-, Ruhepuls- und Schlafdaten lokal aus **Android Health Connect**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/07_hrv_dfa_a1.png"><img src="../img/de/07_hrv_dfa_a1.png" width="240" alt="HRV (DFA α1) Zonen & Schwellentest" /></a>
  <br/><sub><em>Reiter HRV (DFA α1) in Profil & Zonen mit 3-Zonen-Balken & Stufentest</em></sub>
</td>
</tr>
</table>

---

[Vorheriges Kapitel: Lieblingsstrecken](06-automatic-route-clustering.md) | [Nächstes Kapitel: Workout-Auswertung & Perioden](08-workout-aftermath-periods.md) | [Zurück zur Übersicht](index.md)
