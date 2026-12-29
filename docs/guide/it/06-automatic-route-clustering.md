# Capitolo 6: Percorsi preferiti e raggruppamento automatico

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 Motore di riconoscimento automatico dei percorsi

Quasi tutti gli atleti hanno giri abituali, tragitti casa-lavoro o circuiti di allenamento ricorrenti. **aTrainingTracker** riconosce questi schemi in modo del tutto autonomo:

- **Clustering spaziale autonomo**: Al termine di ogni allenamento, un algoritmo di confronto spaziale confronta la traccia GPS con il tuo storico.
- **Percorsi preferiti con mappe 175×120 dp**: Quando percorri più volte tracciati simili, l'app li riunisce automaticamente sotto **Percorsi preferiti**, mostrati con **anteprime mappa ingrandite 175×120 dp**, miglior tempo, distanza e numero di ripetizioni.
- **Denominazione automatica con numerazione progressiva**:
  - Dai un nome a un percorso preferito una sola volta (es. *«bike2work Vaihingen»* o *«Schönbuch-Hausrunde»*) e tutte le future uscite sullo stesso tracciato riceveranno quel nome in automatico.
  - Contatori progressivi (es. *«bike2work Vaihingen #46»*) e traguardi celebrano la tua costanza.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_expanded.png"><img src="../img/06_cluster_expanded.png" width="240" alt="Panoramica Percorsi preferiti" /></a>
  <br/><sub><em>Percorsi preferiti con anteprime 175×120 dp e migliori tempi</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 Dettaglio del cluster e andamento delle prestazioni

Toccando un percorso preferito si apre un'analisi storica approfondita:

- **Andamento delle prestazioni (Durata vs. Velocità)**: Confronta tempi di percorrenza e medie attraverso tutte le ripetizioni storiche dello stesso circuito.
- **Rilevamento automatico dei valori anomali**: Le uscite falsate da soste lunghe, commissioni o forature vengono etichettate automaticamente come **Anomalo** per non alterare le medie di riferimento.
- **Statistiche cumulative e sovrapposizione tracce**: Tieni d'occhio miglior tempo, media, distanza totale e dislivello complessivo mentre tutte le tracce vengono sovrapposte sulla mappa.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_heatmap.png"><img src="../img/06_cluster_heatmap.png" width="240" alt="Dettaglio cluster e mappa di calore" /></a>
  <br/><sub><em>Curva prestazioni con valori anomali e sovrapposizione tracce</em></sub>
</td>
</tr>
</table>

---

[Capitolo precedente: Mappe, percorsi e segmenti](05-maps-routes-climbs-segments.md) | [Capitolo successivo: Fisiologia e zone](07-physiology-training-zones.md) | [Torna all'indice](index.md)
