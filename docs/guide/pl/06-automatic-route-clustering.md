# Rozdział 6: Ulubione trasy i automatyczne grupowanie

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 Silnik automatycznego rozpoznawania tras

Większość sportowców ma stałe pętle treningowe, dojazdy do pracy i ulubione rundy. **aTrainingTracker** rozpoznaje te schematy w pełni samodzielnie w tle:

- **Autonomiczne grupowanie przestrzenne**: Po zakończeniu treningu algorytm dopasowania przestrzennego porównuje zapisany ślad GPS z Twoją historią.
- **Ulubione trasy z mapami 175×120 dp**: Powtarzające się trasy są automatycznie łączone w grupy w sekcji **Ulubione trasy** — z powiększonymi **podglądami mapy 175×120 dp**, najlepszym czasem, dystansem i liczbą powtórzeń.
- **Automatyczne nazywanie z numeracją kolejną**:
  - Nazwij ulubioną trasę raz (np. *„bike2work Vaihingen”* lub *„Schönbuch-Hausrunde”*), a każdy kolejny trening na tej trasie odziedziczy tę nazwę automatycznie.
  - Kolejne numery treningów (np. *„bike2work Vaihingen #46”*) i jubileusze podkreślają Twoją systematyczność.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_expanded.png"><img src="../img/06_cluster_expanded.png" width="240" alt="Przegląd Ulubionych tras" /></a>
  <br/><sub><em>Ulubione trasy z podglądami 175×120 dp i najlepszymi czasami</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 Szczegóły klastra i trend wyników

Dotknięcie dowolnej ulubionej trasy otwiera rozbudowaną analizę historyczną:

- **Trend wyników (Czas vs. Prędkość)**: Porównuj czas przejazdu lub tempo na przestrzeni wszystkich dotychczasowych powtórzeń danej pętli.
- **Automatyczne wykrywanie wartości odstających**: Wyjazdy wyraźnie wolniejsze (np. przez zakupy lub awarię opony) są automatycznie oznaczane jako **Wartość odstająca**, aby nie zafałszować średnich.
- **Statystyki zbiorcze i nałożenie śladów**: Sprawdzaj najlepszy czas, średnią, łączny dystans i sumę przewyższeń przy jednoczesnym podglądzie wszystkich przejazdów na mapie.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_heatmap.png"><img src="../img/06_cluster_heatmap.png" width="240" alt="Szczegóły klastra i mapa śladów" /></a>
  <br/><sub><em>Krzywa wyników z wartościami odstającymi i nakładką śladów</em></sub>
</td>
</tr>
</table>

---

[Poprzedni rozdział: Mapy, trasy i segmenty](05-maps-routes-climbs-segments.md) | [Następny rozdział: Fizjologia i strefy](07-physiology-training-zones.md) | [Powrót do spisu treści](index.md)
