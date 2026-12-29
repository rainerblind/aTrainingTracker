# Hoofdstuk 6: Favoriete routes & automatische routeclustering

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 Automatische routeherkenning

De meeste sporters hebben vaste trainingsrondjes, woon-werkritten of standaardlussen. **aTrainingTracker** herkent deze patronen volledig zelfstandig op de achtergrond:

- **Autonome clustering**: Na het opslaan van een sessie vergelijkt een ruimtelijk clusteralgoritme je GPS-spoor met je eerdere ritten en lopen.
- **Favoriete tracks met 175×120 dp kaarten**: Terugkerende rondes worden automatisch gegroepeerd onder **Favoriete tracks** – overzichtelijk gepresenteerd met vergrote **175×120 dp kaartvoorbeelden**, snelste tijd, afstand en aantal herhalingen.
- **Automatische naamgeving met volgnummering**:
  - Geef een favoriete route één keer een naam (bijv. *'bike2work Vaihingen'* of *'Schönbuch-Hausrunde'*), dan krijgen alle volgende trainingen op dat rondje vanzelf dezelfde naam.
  - Doorlopende volgnummers (bijv. *'bike2work Vaihingen #46'*) en mijlpalen vieren jouw trainingsdiscipline.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_expanded.png"><img src="../img/06_cluster_expanded.png" width="240" alt="Overzicht Favoriete tracks" /></a>
  <br/><sub><em>Favoriete tracks met 175×120 dp kaartvoorbeelden & beste tijden</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 Clusterdetailweergave & prestatieverloop

Tik op een favoriete route om een uitgebreide historische analyse te openen:

- **Prestatieverloop (Duur vs. Tempo)**: Vergelijk je rijtijd of snelheid over alle eerdere herhalingen van precies die ronde.
- **Automatische uitschieter-detectie**: Uitzonderlijk trage of onderbroken ritten (bijv. door boodschappen of een lekke band) worden automatisch gemarkeerd als **Uitschieter** zodat je gemiddelden zuiver blijven.
- **Totaalstatistieken & route-overlay**: Bekijk beste tijd, gemiddelde tijd, totale afstand en hoogtemeters terwijl de gereden sporen over elkaar op de kaart worden getoond.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_heatmap.png"><img src="../img/06_cluster_heatmap.png" width="240" alt="Clusterdetail & heatmap" /></a>
  <br/><sub><em>Prestatiecurve met uitschieter-labels & route-overlay</em></sub>
</td>
</tr>
</table>

---

[Vorig hoofdstuk: Kaarten, routes & segmenten](05-maps-routes-climbs-segments.md) | [Volgend hoofdstuk: Fysiologie & zones](07-physiology-training-zones.md) | [Terug naar het overzicht](index.md)
