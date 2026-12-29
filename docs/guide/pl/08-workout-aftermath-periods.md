# Rozdział 8: Analiza potreningowa, Okresy 2.0 i statystyki roczne

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 Szczegółowa analiza potreningowa, akcje nagłówka i ruch radarowy

Po zakończeniu i zapisaniu treningu otwiera się szczegółowa analiza z konfigurowalnymi kartami (**Przegląd**, **Mapa i wykresy**, **Strefy**, a także *Krzywa mocy* i *Pauzy*, jeśli są dostępne):

- **Ujednolicone ikony akcji w nagłówku**: W prawym górnym rogu subtelna kreska oddziela globalną konfigurację wyświetlania (**`[Tune]`** – *Wygląd i karty (wszystkie treningi)*) od akcji bieżącej sesji (**`[⇄]`** *Zmień ulubioną trasę*, **`[Edit]`** *Edytuj ten trening*, **`[Share]`** *Udostępnij ten trening*).
- **Przegląd i kluczowe metryki**: Czas aktywny/całkowity, dystans, przewyższenia, WP/RI/Load/VI, EF i Pw:Hr, bateria W', sprzęt i notatki w jednym miejscu.
- **Podsumowanie ruchu radarowego (`RadarTrafficSummaryCard`)**: Przy jazdach z radarem tylnym dedykowana karta podsumowuje liczbę wyprzedzających pojazdów, natężenie ruchu (*poj./km* i *poj./h*), maksymalną prędkość zbliżania i pojazdu, wyprzedzania wysokiego ryzyka oraz (dla radarów V2) minimalny odstęp boczny, bliskie wyprzedzania i udział pojazdów ciężarowych — wraz ze znacznikami na mapie.
- **Wygładzanie ERTS po treningu**: Włączone w *Ustawienia eksperckie → Czujniki i GPS*, po zapisaniu automatycznie stosuje dwukierunkowe wygładzanie **Extended Rauch-Tung-Striebel (ERTS)** na śladzie GPS i profilu wysokości, usuwając szum bez przesunięcia fazowego.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_workout_detail.png"><img src="../img/08_workout_detail.png" width="240" alt="Przegląd treningu z ikonami nagłówka i podsumowaniem radaru" /></a>
  <br/><sub><em>Karta Przegląd z akcjami nagłówka, metrykami i Podsumowaniem ruchu radarowego</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 Analiza DFA α1 i podsumowanie pływania

Dla sesji zapisanych z pasem HRV lub na basenie **aTrainingTracker** udostępnia wyspecjalizowane karty diagnostyczne:

- **3-strefowy wykres DFA α1 (odwrócona oś Y)**: W stosie wykresów **DFA α1** prezentowane jest w zakresie `[0,2 – 1,4]` z kolorowymi pasmami stref (zielone/pomarańczowe/czerwone) i **odwróconą osią Y**, dzięki czemu większe obciążenie (niższe α1) rośnie wizualnie w górę tak jak tętno i moc.
- **Wykres rozrzutu DFA α1 i oszacowanie progów**: Karta **Dynamika progów tlenowych DFA α1** zestawia α1 z tętnem, mocą lub tempem wraz z regresją liniową i osiami `T1`/`T2`, uzupełniona o weryfikowane ufnością estymaty **HRVT1 / HRVT2** i **Trwałość autonomiczną** (dryf DFA α1 między początkiem a końcem wysiłku).
- **Podsumowanie pływania (`SwimmingSection` i `SwimWorkoutAdjustCard`)**:
  - Aktywuj dyscyplinę *Pływanie* i domyślną długość basenu (`25 m`, `50 m`, `25 yd` lub *Własna*) w *Ustawienia eksperckie → Pływanie i basen*.
  - Po treningu basenowym (np. zsynchronizowanym z *Polar Verity Sense*) użyj karty **Ustawienia pływania** w szczegółach treningu, aby zmienić długość basenu lub skorygować liczbę długości przyciskami **`+`/`-`** — dystans i tempo pływania przeliczają się od razu.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_hrv_dfa_aftermath.png"><img src="../img/08_hrv_dfa_aftermath.png" width="240" alt="Wykres DFA α1 z odwróconą osią Y i rozrzutem" /></a>
  <br/><sub><em>3-strefowy przebieg DFA α1 (odwrócona oś Y) i wykres progowy</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 Okresy 2.0: widoki tygodni, miesięcy i lat

Aby łatwo przeglądać cykle treningowe i objętość sezonową w ujęciu kalendarzowym:

- **Agregacja kalendarzowa**: Przełączaj płynnie między kartami *Dni*, *Tygodnie*, *Miesiące* i *Lata* w **Okresy**.
- **Karty tygodniowe i miesięczne**:
  - Pokazują sumy czasu, dystansu i przewyższeń wraz ze słupkami dziennymi.
  - Najdłuższy trening danego okresu wyróżniony jest podglądem mapy i kluczowymi liczbami.
- **Filtr sportu**: Filtruj według kolarstwa, biegania lub innych dyscyplin, aby analizować objętość osobno dla każdego sportu.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_periods_screen.png"><img src="../img/08_periods_screen.png" width="240" alt="Widok tygodniowy Okresy 2.0" /></a>
  <br/><sub><em>Widok tygodniowy z wykresem słupkowym i mapą trasy</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 Roczna siatka aktywności (*Aktywność roczna*)

W widoku rocznym siatka **Aktywność roczna** przedstawia każdy dzień roku kalendarzowego na jednym ekranie:

- **Kodowanie kolorami według sportu**:
  - Kafelki przyjmują kolor głównej dyscypliny dnia: **Niebieski** dla roweru, **Pomarańczowy** dla biegu i **Turkusowy** dla innych aktywności.
- **4 poziomy intensywności według kwartyli**:
  - Nasycenie barwy odzwierciedla obciążenie dnia (od delikatnego pastelu po głęboki kolor).
- **Stała motywacja**: Wspiera regularność oraz pozwala natychmiast dostrzec okresy ciężkiej pracy i regeneracji.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_yearly_activity_grid.png"><img src="../img/08_yearly_activity_grid.png" width="240" alt="Roczna siatka aktywności" /></a>
  <br/><sub><em>Roczna siatka z 4-stopniowym kodowaniem kolorów według sportu</em></sub>
</td>
</tr>
</table>

---

[Poprzedni rozdział: Fizjologia i strefy](07-physiology-training-zones.md) | [Następny rozdział: Suwerenność danych i eksport](09-export-cloud-sync.md) | [Powrót do spisu treści](index.md)
