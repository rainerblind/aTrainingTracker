# Chapter 6: Favorite Routes & Automatic Route Clustering

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 Automatic Route Recognition Engine

Athletes naturally develop regular training circuits, commuting corridors, and weekend loops. **aTrainingTracker** detects and groups these recurring courses completely autonomously:

- **Autonomous Spatial Clustering**: After completing any workout, an onboard spatial matching engine compares the recorded trajectory against your historic GPS database.
- **Favorite Route (*Lieblingsstrecken*) Grouping with 175×120 dp Maps**: When identical courses are traversed repeatedly, they are automatically organized into cohesive route clusters featuring enlarged **175×120 dp landscape map previews**, best times, distances, and repetition counts.
- **Auto-Naming with Sequential Numbering**:
  - Name a favorite route once (e.g. *"bike2work Vaihingen"* or *"Schönbuch-Hausrunde"*), and every subsequent session on that trajectory inherits that descriptive title.
  - Sequential workout iteration counters (e.g. *"bike2work Vaihingen #46"*) and milestone celebration jubilee dialogs track your long-term athletic consistency.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_expanded.png"><img src="../img/06_cluster_expanded.png" width="240" alt="Favorite Routes Overview" /></a>
  <br/><sub><em>Favorite routes list with 175×120 dp map previews & best times</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 Cluster Detail View & Longitudinal Performance

Tapping on any cluster opens a comprehensive retrospective inspection view:

- **Performance Progression (Duration vs. Pace)**: Compare your completion times and velocities across every historical repetition of that specific loop.
- **Automated Outlier Detection**: Sessions interrupted by excessive traffic, shopping stops, or mechanical punctures are automatically tagged as **Outlier** (*Ausreißer*) to keep benchmark averages clean.
- **Aggregate Analytics & Track Heatmaps**: View best times, lifetime mileage, elevation gain, and repeating polyline heatmaps overlaid directly on the map.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_heatmap.png"><img src="../img/06_cluster_heatmap.png" width="240" alt="Cluster Detail View & Heatmap" /></a>
  <br/><sub><em>Performance curve with outlier tagging & polyline heatmap</em></sub>
</td>
</tr>
</table>

---

[Previous Chapter: Maps, Routes & Segments](05-maps-routes-climbs-segments.md) | [Next Chapter: Physiology & Training Zones](07-physiology-training-zones.md) | [Back to Table of Contents](index.md)
