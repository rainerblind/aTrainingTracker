# Rozdział 7: Fizjologia, strefy treningowe i analiza wydolności

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 7-strefowy model Coggana, FTP, CP i W'

Naukowe sterowanie treningiem wymaga dokładnych progów fizjologicznych. W ekranie **Profil i strefy** (w **Kondycja i fizjologia**) dostosujesz indywidualnie swoje strefy mocy i tętna:

- **Funkcjonalna moc progowa (FTP)**: Podstawa dla 7 stref mocy Coggana (od *Z1 Regeneracja* przez *Z4 Próg* aż po *Z6/Z7 Wydolność beztlenowa*).
- **Moc krytyczna (CP) i pojemność pracy beztlenowej (W')**:
  - `CP`: Próg długotrwale utrzymywanej mocy tlenowej w watach.
  - `W'`: Twoja skończona rezerwa energii beztlenowej powyżej CP w kilodżulach (kJ).
  - **Wbudowany kalkulator 2-punktowy CP i W'**: Wpisz dwa maksymalne wysiłki (all-out), aby algebraicznie wyliczyć CP i W'.
- **Strefy tętna**: Automatyczne wyznaczanie granic według wzoru Karvonena z uwzględnieniem tętna spoczynkowego i maksymalnego.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_training_zones.png"><img src="../img/07_training_zones.png" width="240" alt="7-strefowy model mocy Coggana" /></a>
  <br/><sub><em>Konfiguracja stref mocy Coggana w Profilu i strefach</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 Metryki naukowe i histogramy stref

W trakcie i po treningu **aTrainingTracker** wylicza zaawansowane wskaźniki fizjologii wysiłku i szczegółowe histogramy rozkładu:

- **Moc ważona ($\text{WP}$)**: Moc ważona oddająca rzeczywisty koszt fizjologiczny wysiłków o zmiennej intensywności (przyspieszenia, podjazdy, zjazdy).
- **Intensywność względna ($\text{RI}$)**: Stosunek WP do aktualnego FTP ($\text{RI} = \text{WP} / \text{FTP}$).
- **Obciążenie treningowe ($\text{Load}$)**: Miara całkowitej dawki fizjologicznej jednostki:
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Bateria beztlenowa Skiba ($W'_{\text{bal}}$)**: Pokazuje na żywo, ile kilodżuli rezerwy beztlenowej pozostało do dyspozycji i jak szybko regeneruje się poniżej CP.
- **Współczynnik efektywności ($\text{EF}$) i dryf tlenowy ($\text{Pw:Hr}$)**: Stosunek mocy do tętna. Dryf $\text{Pw:Hr} > 5\%$ sygnalizuje zmęczenie sercowo-naczyniowe.
- **Histogramy mocy i tętna**: W karcie **Strefy** w każdej chwili przełączasz widok między *Pasek*, *Kolumny* oraz dokładny *Histogram*, aby sprawdzić dokładny rozkład czasu w strefach.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_power_distribution.png"><img src="../img/07_power_distribution.png" width="240" alt="Rozkład mocy i tętna" /></a>
  <br/><sub><em>Histogramy stref tętna i mocy w karcie Strefy</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 Obciążenie treningowe i forma (Training Load & Form)

Wbudowany wykres **Obciążenie treningowe i forma** modeluje długoterminowy rozwój dyspozycji na podstawie modelu impuls-odpowiedź Banistera:

- **Kondycja (42d)**: Wykładniczo wygładzone obciążenie treningowe z ostatnich 42 dni (niebieska krzywa).
- **Zmęczenie (7d)**: Krótkoterminowe zmęczenie z ostatnich 7 dni (różowa krzywa).
- **Forma (równowaga)**: Różnica między kondycją a zmęczeniem ($\text{Form} = \text{Fitness} - \text{Fatigue}$, pomarańczowa krzywa). Dodatnia wartość oznacza optymalną świeżość startową.
- **Współczynnik obciążenia (ACWR)** i **7-dniowe tempo wzrostu**: Chronią przed przetrenowaniem i wspierają precyzyjne wyciszenie przed startem.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_telemetry_charts.png"><img src="../img/07_telemetry_charts.png" width="240" alt="Obciążenie treningowe i forma" /></a>
  <br/><sub><em>Krzywe Kondycji, Zmęczenia i Formy</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 HRV, live DFA α1 i poranna gotowość

Od wersji 5.0.0 **aTrainingTracker** zawiera pełny pakiet zmienności rytmu zatokowego (HRV) do sterowania progiem tlenowym i codziennej diagnostyki regeneracji:

- **Strumień interwałów RR uderzenie po uderzeniu**: Zalecany jest pas piersiowy EKG bez wewnętrznego wygładzania (np. *Polar H10*, *Polar H9*, *Garmin HRM-Dual / Pro / Pro Plus*). Czujniki stosujące wygładzanie w oprogramowaniu są wykrywane automatycznie z ostrzeżeniem.
- **Kafelki na żywo (`DFA α1`, `rMSSD`, `SDNN`, `Art. %`)**:
  - **DFA α1** obliczane jest w przesuwnym oknie 2-minutowym (aktualizowane co 5 s), a **rMSSD** w oknie 60-sekundowym.
  - **3-strefowy pasek** od razu pokazuje obciążenie autonomiczne: **Baza Tlenowa > 0,75** (zielony, Strefa 2), **Przejście Progowe 0,50–0,75** (pomarańczowy, Strefa 3) i **Wysoka Intensywność / Beztlenowa < 0,50** (czerwony, Strefa 4).
  - Konfigurowalny próg artefaktów (domyślnie `5,0 %`, regulacja `3,0 %–5,0 %`) automatycznie odrzuca zaszumione okna.
- **Karta HRV (DFA α1) i prowadzony test progowy**:
  - W **Profil i strefy → HRV (DFA α1)** dopasujesz progi `T1` (`0,75`) i `T2` (`0,50`) oraz wygląd wskaźników.
  - Dotknij **Rozpocznij prowadzony test progowy**, aby wykonać **Progresywny test stopniowy** (stopnie 3- lub 4-minutowe) albo **Test ciągłej rampy** (z korektą MRT) dla Kolarstwa (waty) lub Biegania (tempo). Gdy DFA α1 utrzymuje się poniżej `0,45` przez 60 s, test wyznacza `HRVT1` i `HRVT2` submaksymalnie, bez jazdy do odmowy.
- **Poranny pomiar HRV i Health Connect**:
  - Po przebudzeniu wykonaj 60 s lub 120 s pomiaru spoczynkowego (pas EKG lub optyczne PPI z *Polar Verity Sense* w oddzielnej bazie optycznej, z automatycznym wydłużeniem przy artefaktach ruchu) i połącz go opcjonalnie z **Poranny sen i samopoczucie** (długość i jakość snu, energia, odczucie mięśni, tagi kontekstu).
  - W **Trend gotowości HRV** porównujesz 7-dniową średnią z 60-dniowym korytarzem SWC. Opcjonalnie aplikacja lokalnie importuje nocne HRV spoczynkowe, tętno spoczynkowe i sen z **Android Health Connect**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_hrv_dfa_a1.png"><img src="../img/07_hrv_dfa_a1.png" width="240" alt="Strefy HRV (DFA α1) i test progowy" /></a>
  <br/><sub><em>Karta HRV (DFA α1) w Profilu i strefach z paskiem 3 stref i testem prowadzonym</em></sub>
</td>
</tr>
</table>

---

[Poprzedni rozdział: Ulubione trasy](06-automatic-route-clustering.md) | [Następny rozdział: Analiza potreningowa i Okresy](08-workout-aftermath-periods.md) | [Powrót do spisu treści](index.md)
