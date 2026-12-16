# Rozdział 2: Czujniki, urządzenia i podwójny protokół (BLE i ANT+)

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Parowanie czujników Bluetooth LE i ANT+

**aTrainingTracker** posiada wszechstronny silnik wieloprotokołowy do równoczesnej obsługi czujników Bluetooth Low Energy (BLE) i natywnego ANT+:

- **Obsługiwane profile**:
  - Pasy piersiowe i opaski optyczne tętna (BLE Heart Rate oraz ANT+ HRM, w tym interwały RR do HRV / DFA α1)
  - Mierniki mocy rowerowej (BLE Cycling Power i ANT+ PWR, w tym balans lewa/prawa)
  - Czujniki kadencji i prędkości (BLE CSC i ANT+ BSC)
  - Radary rowerowe i inteligentne światła tylne (BLE V1/V2 oraz ANT+ `0x28`/`0x23`)
  - Dynamika biegu i czujniki biegowe (BLE RSC i ANT+ Stride), czujniki temperatury oraz czujniki ciśnienia w oponach BLE iTPMS
- **Wyszukiwanie i zarządzanie**:
  Otwórz **Wszystkie czujniki** w menu bocznym (karty *Połączone* / *Sparowane* / *Znane*). Aplikacja automatycznie wyszukuje aktywne nadajniki w zasięgu i w razie potrzeby okresowo ponawia próby połączenia utraconych czujników. Przełącznikiem szybko aktywujesz lub rozłączasz poszczególne urządzenia, a przyciskiem `+` dodajesz nowe.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_sensor_pairing.png"><img src="../img/02_sensor_pairing.png" width="240" alt="Parowanie i przegląd czujników" /></a>
  <br/><sub><em>Przegląd wszystkich znanych i sparowanych czujników</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 Czujniki telefonu, kalibracja barometryczna i Open-Meteo DEM

Sam pomiar wysokości z GPS podlega wahaniom atmosferycznym i geometrycznym ($\pm 15\text{--}30\text{ m}$). Jeśli Twój smartfon ma wbudowany barometr, **aTrainingTracker** łączy ten precyzyjny czujnik ciśnienia z danymi topograficznymi terenu:

- **Ulubione lokalizacje**: Zapisz stałe punkty odniesienia (np. dom lub start stałej pętli) ze znaną wysokością bezwzględną. Na liście wyświetlają powiększone **podglądy mapy 175×120 dp**. Gdy rozpoczynasz tam trening, aplikacja automatycznie kalibruje barometr bez początkowego dryfu.
- **Kalibracja ręczna**: W każdej chwili możesz otworzyć panel **Kalibruj wysokość** z menu lub ikony wysokości, wpisać aktualną wysokość odniesienia i opcjonalnie zapisać miejsce jako ulubioną lokalizację.
- **Open-Meteo DEM i źródła zapasowe**: Oprócz barometru, GPS i Google Fused Location źródło *Wysokość topograficzna (DEM)* porównuje Twoją pozycję z modelami terenu zapisanymi lokalnie w trasach lub pobieranymi online z **Open-Meteo**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_altitude_calibration.png"><img src="../img/02_altitude_calibration.png" width="240" alt="Barometryczna kalibracja wysokości" /></a>
  <br/><sub><em>Okno ręcznej i lokalizacyjnej kalibracji wysokości</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 Priorytet czujników, ochrona przed zanikiem i stan baterii

Gdy dostępnych jest kilka czujników dla tej samej wielkości (np. moc przez BLE i ANT+ lub prędkość z koła i GPS):

1. **Czujnik sprzętowy ma pierwszeństwo przed GPS**: Bezpośredni pomiar obrotów koła zawsze wygrywa z prędkością satelitarną (nieocenione w tunelach i gęstych lasach), z opcją ciągłej autokalibracji obwodu koła przez GNSS.
2. **Płynne przełączanie (*Failover*)**: Jeśli sygnał jednego protokołu na chwilę zaniknie, drugi protokół, **ATT-Fused** lub wbudowany GPS natychmiast przejmują pomiar bez luk w zapisie.
3. **Widok dwóch protokołów i baterii**: W **Wszystkie czujniki** natychmiast odróżnisz czujniki BLE (niebieskie ikony, np. *Assioma Duo*, *Garmin Varia RTL515*, *Polar H10*), natywne czujniki ANT+ (czarne ikony, np. *Magene S3+*) oraz źródła wbudowane i fuzyjne (*ATT-Fused*) wraz z poziomem baterii i czasem ostatniego kontaktu.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_dual_protocol.png"><img src="../img/02_dual_protocol.png" width="240" alt="Lista czujników obu protokołów i stan baterii" /></a>
  <br/><sub><em>Czujniki BLE i ANT+, ATT-Fused, radar i stan baterii</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 Radar rowerowy i inteligentne światło tylne (BLE V1/V2 i ANT+)

Od wersji 5.0.0 **aTrainingTracker** oferuje pełną obsługę tylnych radarów rowerowych oraz inteligentnych świateł (np. Garmin Varia, Magene, Bryton, Wahoo):

- **Łączność dwuprotokołowa**: Łączy radary zarówno przez **Bluetooth LE** (telemetria V1 oraz 2D **V2** z wielkością pojazdu i bocznym odstępem wyprzedzania, w tym z bezpośrednią podpowiedzią parowania Bluetooth, gdy radar V2 działa w trybie V1), jak i natywnie przez **ANT+** (profil Bike Radar `0x28` oraz profil światła `0x23`).
- **Wizualna nakładka radaru (`RadarEdgeOverlay`)**:
  - **Kompaktowy pasek**: Wąski pasek przy lewej lub prawej krawędzi ekranu z kolorowymi punktami pojazdów i poziomami zagrożenia.
  - **Smart Overlay**: Pokazuje pojazdy przy krawędzi dla radarów 1D i pełne pasy 2D dla radarów V2 — do wyboru jako **Kompaktowa plakietka** lub **Widok z góry** z sylwetkami (lekki pojazd, samochód, ciężarówka/autobus), odległością i prędkością zbliżania.
  - **Wyświetlanie czystej drogi**: Do wyboru *Wąski pasek*, *Tylko plakietka* lub *Autoukrywanie (3s)*.
- **Alerty dźwiękowe, haptyczne i szybkie wyciszanie**:
  - Konfigurowalne tryby alertów (*Wszystkie*, *Zbliżanie*, *Tylko szybkie ≥ 30 km/h*, *Wyciszony*), opcjonalny **Dźwięk przestrzenny stereo 3D** w słuchawkach (ruch prawo-/lewostronny, kliknięcie zmiany pasa, ton adaptacyjny do prędkości), wzmocnienie głośnika i wibracje.
  - **Wyciszenie dźwięku radaru**: Z szybkiego menu wyciszysz sygnały na *15 min*, *30 min*, przełączysz na *Tylko wysokie zagrożenie* lub *Wycisz do końca trasy*. **Synchronizacja dźwięku trybu peletonu** i **Inteligentny filtr korków miejskich** tłumią powtarzalne sygnały podczas jazdy w grupie lub w korku.
- **Sterowanie światłem tylnym i światłem hamowania**:
  - Otwórz **Tylne światło radaru**, aby przełączać między trybem *Ręcznym*, *Stałym trybem* (automatyczne włączanie/wyłączanie z treningiem) i *Automatycznym* (reaguje na światło dzienne, tunele, zmierzch i ruch) oraz trybami świecenia *Wyłączone (Tylko radar)*, *Ciągłe*, *Peleton*, *Miganie w dzień* i *Miganie w nocy*.
  - **Tryb StVZO**: W lampkach zgodnych z StVZO niedozwolone tryby migania są automatycznie ukrywane.
  - **Światło hamowania po zwolnieniu**: Rozjaśnia tylne światło na 2,0 s przy gwałtownym hamowaniu wykrytym przez IMU/GPS telefonu (automatycznie pomijane w radarach z własnym czujnikiem hamowania, np. RearVue 820).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_radar_light_sheet.png"><img src="../img/02_radar_light_sheet.png" width="240" alt="Smart Overlay radaru i sterowanie światłem tylnym" /></a>
  <br/><sub><em>Nakładka 2D Smart Overlay radaru z panelem światła tylnego i wyciszenia</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Ekosystem Polar H10 i Verity Sense

Dla **Polar H10** (pas piersiowy EKG) oraz **Polar Verity Sense** (optyczna opaska na ramię/do pływania) **aTrainingTracker** zapewnia głęboką natywną integrację (Android 13+ dla pamięci offline i IMU na żywo):

- **Zapis offline w pamięci flash i automatyczne uzupełnianie**: Włącz **Zapasowe nagrywanie** w ustawieniach czujnika, aby zapisywać dane bezpośrednio w pamięci wewnętrznej czujnika (tętno + interwały RR w Polar H10; optyczne tętno 1 Hz w Polar Verity Sense). Po zanikach Bluetooth lub pływaniu z telefonem w szatni aplikacja automatycznie uzupełnia brakujące fragmenty po zakończeniu treningu — jeśli natychmiastowa synchronizacja się nie powiedzie, w analizie pojawi się baner (**Synchronizuj teraz**).
- **Dynamika biegu i kadencja IMU 200 Hz na żywo**: Przez pojedyncze połączenie Polar pas **Polar H10** przesyła dane akcelerometru z klatki piersiowej z częstotliwością **200 Hz**, obliczając na żywo kadencję biegu i **Dynamikę biegu** (*Odchylenie pionowe*, *Czas kontaktu z podłożem*, *Bilans czasu kontaktu L/P*, *Długość kroku* oraz *Odchylenie do długości*) bez osobnego czujnika biegowego. **Polar Verity Sense** w niebieskim trybie czujnika podaje kadencję na żywo przez IMU (ACC/GYRO).
- **Tryb pływania Polar Verity Sense**: Rejestruj treningi basenowe bezpośrednio w trybie pływania Verity Sense. Po wyjściu z wody naciśnij przycisk na czujniku (powrót do niebieskiej diody) i zsynchronizuj tętno oraz czasy nawrotów prosto do treningu pływackiego (zobacz też Rozdział 8.2).

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 Odometria 3D ATT-Fused i barometryczny EKF

Wirtualny czujnik 3D **ATT-Fused** łączy odometrię poziomą oraz fuzję wysokości i nachylenia w jednym elastycznie konfigurowanym źródle:

- **Fuzja pozycji i prędkości (5-stanowy EKF)**: Łączy **pozycje GNSS**, sparowane **czujniki koła** (z ciągłą **autokalibracją koła** względem GNSS) oraz **żyroskop 3D** smartfona, zapewniając ciągły zapis w tunelach, miejskich kanionach i gęstych lasach.
- **Fuzja wysokości i nachylenia (Pionowy filtr Kalmana)**: Łączy **Wysokość barometryczną**, **Wysokość topograficzną (DEM)** (lokalna pamięć tras i Open-Meteo), **Wysokość GPS** do długoterminowej korekty dryfu oraz **sprzężenie prędkości** (blokada postoju i $\mathrm{d}h = g \cdot \mathrm{d}s$), dzięki czemu na postoju nie przybywają fałszywe metry przewyższenia, a nachylenie reaguje błyskawicznie.
- **Precyzyjna kontrola**: Dotknij **ATT-Fused** w **Wszystkie czujniki**, aby niezależnie włączać lub wyłączać sekcje *Fuzja pozycji i prędkości* oraz *Fuzja wysokości i nachylenia* lub poszczególne czujniki wejściowe.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_att_fused_config.png"><img src="../img/02_att_fused_config.png" width="240" alt="Konfiguracja 3D ATT-Fused" /></a>
  <br/><sub><em>Konfiguracja ATT-Fused (Pozycja, prędkość, wysokość i nachylenie)</em></sub>
</td>
</tr>
</table>

---

[Poprzedni rozdział: Szybki start](01-quick-start.md) | [Następny rozdział: Sprzęt i macierz czujników](03-equipment-sensor-matrix.md) | [Powrót do spisu treści](index.md)
