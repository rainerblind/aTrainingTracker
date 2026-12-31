# Kapitel 1: Schnellstart & Erstes Training

[Deutsch](../de/01-quick-start.md) | [English](../en/01-quick-start.md) | [Español](../es/01-quick-start.md) | [Français](../fr/01-quick-start.md) | [Italiano](../it/01-quick-start.md) | [日本語](../ja/01-quick-start.md) | [Nederlands](../nl/01-quick-start.md) | [Polski](../pl/01-quick-start.md) | [Português](../pt/01-quick-start.md)

<a id="quick-start-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.1 Der Start-Tab & Sportart-Auswahl

Wenn du **aTrainingTracker** öffnest, startest du direkt im ersten Tab **Start** – du kannst sofort nur mit deinem Smartphone loslegen oder beliebig viele Sensoren vom lockeren Feierabendlauf bis zum Marathon oder Ironman koppeln:

- **Sensor-Statusleiste (ganz oben)**: Zeigt dir auf einen Blick, welche internen und externen Sensoren bereits aktiv sind (Trainingszeit, GPS, Höhe, Speicherkarte sowie – sobald verbunden – Geschwindigkeit, Trittfrequenz, Herzfrequenz und Leistung).
- **Bekannte Orte**: Startest du an einem gespeicherten Referenzpunkt (z. B. *„Zu Hause erkannt"*), kalibriert die App den barometrischen Höhenmesser automatisch auf die hinterlegte Meereshöhe.
- **Sensorsuche (`Suchen`)**: Sobald du gekoppelte ANT+- oder Bluetooth-LE-Sensoren besitzt, sucht die App beim Öffnen automatisch danach. Mit **Suchen** kannst du jederzeit einen neuen Suchlauf starten.
- **Aufzeichnung starten**: Ein Tipp auf das große blaue **Play-Symbol** startet dein Training.
  - *Hinweis zu Berechtigungen:* Erst beim allerersten Start fragt die App schrittweise die nötigen Freigaben ab: **Standort** (für GPS), **Benachrichtigungen** (für die laufende Statusanzeige), **Geräte in der Nähe / Bluetooth** (nur falls BLE-Sensoren gekoppelt sind), **Hintergrund-Standort („Immer zulassen")** sowie die Ausnahme von der **Akku-Optimierung**, damit Android lange Touren bei gesperrtem Display nicht abbricht.
- **Sportart (`Laufen`, `Radeln`, `Andere`)**: Solange nur GPS oder ein Brustgurt aktiv ist, steht die Auswahl auf *Andere*. Sobald sich ein Rad-Sensor (Speed, Trittfrequenz oder Wattmesser) verbindet, schaltet die App automatisch auf **Radeln**; bei einem Laufsensor auf **Laufen**. Du kannst die Sportart jederzeit auch manuell antippen.
- **Route wählen (unten)**: Lade optional eine GPX-Strecke aus einer Datei oder deinem Verlauf für die Karten- und Höhenprofil-Navigation.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/01_control_tracking.png"><img src="../img/de/01_control_tracking.png" width="240" alt="Start-Tab & Sportart-Auswahl" /></a>
  <br/><sub><em>Der Start-Tab vor Trainingsbeginn</em></sub>
</td>
</tr>
</table>

---

<a id="live-cockpit-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.2 Das Live-Cockpit & Direktstart

Wischst du nach links (oder tippst oben auf **Standard**, **Leistung**, **Karte** oder **Runden**), wechselst du in die Live-Datenansichten:

- **Übersichtliche Datenkacheln mit Live-Sparklines**: Zeigt dir während der Fahrt aktive Zeit, Distanz, Uhrzeit, Geschwindigkeit, Trittfrequenz, Herzfrequenz und Leistung – jeweils mit 5-Minuten-Verlaufskurve (*Sparkline*) und farbcodiertem Zonenbalken.
- **Direktstart aus dem Cockpit**: Falls du dich schon im Cockpit befindest, bevor die Aufzeichnung läuft, erscheint oben ein kompaktes Banner **Nicht gestartet** mit direktem **Start**-Button, damit du nicht erst zum *Start*-Tab zurückwechseln musst.
- **Radar-Overlay, Rücklicht & Fahrradklingel**: Am Bildschirmrand zeigt das optionale Radar-Overlay herannahende Fahrzeuge an. Unten stehen der **Rücklicht-Schnellschalter** (bei gekoppeltem Radar-Licht) und der orange **Klingel-Button** jederzeit griffbereit (kurz antippen für einzelnes Klingeln, gedrückt halten für Dauerklingeln).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/01_cockpit_standard.png"><img src="../img/de/01_cockpit_standard.png" width="240" alt="Standard Live-Cockpit" /></a>
  <br/><sub><em>Aktives Live-Cockpit mit Zonenbalken, Sparklines, Radar & Klingel</em></sub>
</td>
</tr>
</table>

---

<a id="starting-and-pausing-workouts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.3 Auto-Pause, Manuelle Pause & Beenden

Während der Fahrt kümmert sich **aTrainingTracker** automatisch um Ampelstopps und Pausen:

- **Automatische Pause (`Auto-Pause`)**: Sobald du anhältst und deine Geschwindigkeit unter die eingestellte Schwelle fällt, wechselt die App auf **Auto-Pause** und hält die aktive Trainingszeit an. Im Cockpit erscheint ein gelbes Banner – möchtest du im Stand trotzdem weiter aufzeichnen, tippe einfach auf **Jetzt fortsetzen**.
- **Manuell pausieren**: Um das Training selbst zu unterbrechen, wechsle auf den ersten Tab ganz links (der während der Fahrt **Tracking** heißt) und tippe auf das große **Pause**-Symbol.
- **Fortsetzen oder Beenden (`Stopp`)**: Sobald das Training pausiert ist, heißt der erste Tab **Pause** und zeigt zwei große Symbole nebeneinander:
  - **Fortsetzen (Play)**: Nimmt die Aufzeichnung wieder auf.
  - **Stopp (Quadrat)**: Beendet das Training und speichert die Einheit sofort in der lokalen Datenbank (und startet je nach Einstellung den automatischen Export).
- **Verbundene Sensoren & Segmente im Blick**: Auch während einer Pause siehst du im *Pause*-Tab jederzeit den aktuellen Live-Status deiner gekoppelten Sensoren; unterwegs blendet das Cockpit zudem Strava Live-Segmente automatisch am unteren Rand ein (siehe Kapitel 5.3).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/01_auto_paused.png"><img src="../img/de/01_auto_paused.png" width="240" alt="Auto-Pause & Live-Segment" /></a>
  <br/><sub><em>Auto-Pause-Banner & Live-Segment im Cockpit</em></sub>
</td>
</tr>
</table>

---

[Nächstes Kapitel: Sensoren & Hardware](02-sensors-dual-protocol.md) | [Zurück zur Übersicht](index.md)
