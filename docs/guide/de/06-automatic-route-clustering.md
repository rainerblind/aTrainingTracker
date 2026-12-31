# Kapitel 6: Lieblingsstrecken & Automatische Routen-Clustering

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 Die automatische Streckenerkennung

Die meisten Athleten haben feste Hausrunden, Pendelwege oder Standard-Trainingsstrecken. **aTrainingTracker** erkennt diese Muster vollkommen autonom im Hintergrund:

- **Autonomes Clustering**: Nach dem Beenden einer Einheit vergleicht ein intelligenter räumlicher Clustering-Algorithmus den GPS-Track mit deinen früheren Aufzeichnungen.
- **Lieblingsstrecken-Gruppierung mit 175×120-dp-Karten**: Werden wiederkehrende Streckenverläufe erkannt, fasst die App diese automatisch zu einem gemeinsamen Cluster unter **Lieblingsstrecken** zusammen – übersichtlich präsentiert mit vergrößerten **175×120-dp-Kartenvorschauen** im Querformat, Bestzeit, Distanz und Wiederholungszähler.
- **Automatische Workout-Benennung mit Nummerierung**:
  - Benennst du eine Lieblingsstrecke einmalig (z. B. *„bike2work Vaihingen"* oder *„Schönbuch-Hausrunde"*), erhalten alle zukünftigen Einheiten auf dieser Route automatisch denselben Namen.
  - Mit fortlaufenden Workout-Zählern (z. B. *„bike2work Vaihingen #46"*) und Meilenstein-Jubiläen feiert die App deine Trainingsdisziplin.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/06_cluster_expanded.png"><img src="../img/de/06_cluster_expanded.png" width="240" alt="Lieblingsstrecken-Übersicht" /></a>
  <br/><sub><em>Lieblingsstrecken mit 175×120-dp-Kartenvorschauen & Bestzeiten</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 Cluster-Detailansicht & Leistungsverlauf

Tippst du auf eine Lieblingsstrecke, öffnet sich eine umfassende historische Analyse:

- **Leistungsverlauf (Dauer vs. Tempo)**: Vergleiche deine Fahrzeit oder Geschwindigkeit über alle bisherigen Wiederholungen dieser Stammrunde.
- **Automatische Ausreißer-Erkennung**: Ungewöhnlich langsame oder schnelle Fahrten (z. B. durch Stadtbummel oder Reifenpanne) werden automatisch als **Ausreißer** markiert, damit sie deine Durchschnitte nicht verfälschen.
- **Summen-Statistiken & Track-Überlagerung**: Behalte Bestzeit, Durchschnittszeit, Gesamtdistanz und Gesamt-Höhenmeter im Blick, während die Streckenführung farbig auf der Karte visualisiert wird.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/06_cluster_heatmap.png"><img src="../img/de/06_cluster_heatmap.png" width="240" alt="Cluster-Detailansicht & Heatmap" /></a>
  <br/><sub><em>Leistungsverlauf mit Ausreißer-Erkennung & Track-Überlagerung</em></sub>
</td>
</tr>
</table>

---

[Vorheriges Kapitel: Karten, Routen & Segmente](05-maps-routes-climbs-segments.md) | [Nächstes Kapitel: Physiologie & Zonen](07-physiology-training-zones.md) | [Zurück zur Übersicht](index.md)
