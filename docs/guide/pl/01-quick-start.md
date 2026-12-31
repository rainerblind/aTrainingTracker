# Rozdział 1: Szybki start i pierwszy trening

[Deutsch](../de/01-quick-start.md) | [English](../en/01-quick-start.md) | [Español](../es/01-quick-start.md) | [Français](../fr/01-quick-start.md) | [Italiano](../it/01-quick-start.md) | [日本語](../ja/01-quick-start.md) | [Nederlands](../nl/01-quick-start.md) | [Polski](../pl/01-quick-start.md) | [Português](../pt/01-quick-start.md)

<a id="quick-start-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.1 Karta Start i wybór dyscypliny

Po otwarciu **aTrainingTracker** trafiasz od razu na kartę **Start** — możesz ruszyć natychmiast z samym smartfonem albo sparować czujniki od rekreacyjnych treningów aż po maraton czy zawody Ironman:

- **Pasek statusu czujników (u samej góry)**: Pokazuje od razu, które czujniki wewnętrzne i zewnętrzne są aktywne (czas treningu, GPS, wysokość, pamięć, a po połączeniu także prędkość, kadencja, tętno i moc).
- **Ulubione lokalizacje**: Gdy zaczynasz trening w zapisanym punkcie odniesienia (np. *„Dom wykryty”*), aplikacja automatycznie kalibruje wysokościomierz barometryczny do zapisanej wysokości nad poziomem morza.
- **Wyszukiwanie czujników (`Szukaj`)**: Jeśli masz sparowane czujniki ANT+ lub Bluetooth LE, aplikacja szuka ich automatycznie przy uruchomieniu. Przyciskiem **Szukaj** możesz w każdej chwili rozpocząć nowe skanowanie.
- **Rozpocznij trening**: Dotknięcie dużego niebieskiego przycisku **Play** uruchamia zapis.
  - *Uprawnienia:* Przy pierwszym uruchomieniu aplikacja prosi krok po kroku o niezbędne zgody: **Lokalizacja** (dla śladu GPS), **Powiadomienia** (dla statusu na pasku), **Urządzenia w pobliżu / Bluetooth** (jeśli używasz czujników BLE), **Lokalizacja w tle („Zezwalaj zawsze”)** oraz wyłączenie **Optymalizacji baterii**, aby Android nie przerywał długich tras przy zablokowanym ekranie.
- **Dyscypliny (`Bieg`, `Rower`, `Inne`)**: Dopóki działa sam GPS lub pas tętna, wybrana jest opcja *Inne*. Gdy połączy się czujnik rowerowy (prędkości, kadencji lub mocy), aplikacja automatycznie przełącza się na **Rower**, a przy czujniku biegowym na **Bieg**. Możesz też ręcznie dotknąć dowolnego sportu w każdej chwili.
- **Wybierz trasę (na dole)**: Opcjonalnie wczytaj ślad GPX z pliku lub historii, aby korzystać z nawigacji na mapie i profilu wysokości.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_control_tracking.png"><img src="../img/01_control_tracking.png" width="240" alt="Karta Start i wybór sportu" /></a>
  <br/><sub><em>Karta Start przed rozpoczęciem rejestracji</em></sub>
</td>
</tr>
</table>

---

<a id="live-cockpit-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.2 Kokpit na żywo i szybki start

Przesuń palcem w lewo (lub dotknij **Standard**, **Moc**, **Mapa** albo **Okrążenia** na górnym pasku), aby wejść do widoków telemetrii na żywo:

- **Czytelne kafelki z wykresami sparkline**: Wyświetlają czas aktywny, dystans, godzinę, prędkość, kadencję, tętno i moc — każdy z 5-minutowym wykresem przebiegu i kolorowym wskaźnikiem strefy.
- **Bezpośredni start z kokpitu**: Jeśli przejdziesz do kokpitu przed uruchomieniem zapisu, na górze pojawi się kompaktowy baner **Nie rozpoczęto** z przyciskiem **Start**, dzięki czemu nie musisz wracać do karty *Start*.
- **Nakładka radaru, światło tylne i dzwonek**: Opcjonalny pasek krawędziowy pokazuje zbliżające się pojazdy. Na dole zawsze masz pod ręką **szybki przełącznik tylnego światła radaru** (przy podłączonym radarze ze światłem) oraz pomarańczowy przycisk **dzwonka** (krótkie dotknięcie daje pojedynczy dźwięk, przytrzymanie dzwoni ciągle).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_cockpit_standard.png"><img src="../img/01_cockpit_standard.png" width="240" alt="Standardowy kokpit na żywo" /></a>
  <br/><sub><em>Aktywny kokpit na żywo ze wskaźnikami stref, wykresami, radarem i dzwonkiem</em></sub>
</td>
</tr>
</table>

---

<a id="starting-and-pausing-workouts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.3 Autopauza, pauza ręczna i zatrzymanie

Podczas jazdy lub biegu **aTrainingTracker** automatycznie obsługuje postoje na światłach i przerwy:

- **Autopauza (`Autopauza`)**: Gdy się zatrzymasz i prędkość spadnie poniżej ustawionego progu, aplikacja przechodzi w tryb **Autopauza** i wstrzymuje aktywny czas treningu. W kokpicie pojawia się żółty baner — jeśli chcesz rejestrować mimo postoju, dotknij **Wznów teraz**.
- **Pauza ręczna**: Aby samemu wstrzymać zapis, wróć na pierwszą kartę z lewej (podczas aktywności nazywa się **Śledzenie**) i dotknij dużej ikony **Pauza**.
- **Wznowienie lub zatrzymanie (`Stop`)**: Po wstrzymaniu pierwsza karta nosi nazwę **Pauza** i pokazuje dwa duże przyciski obok siebie:
  - **Wznów (Play)**: Wznawia rejestrowanie treningu.
  - **Stop (Kwadrat)**: Kończy sesję, natychmiast zapisuje trening w lokalnej bazie SQLite i uruchamia skonfigurowany eksport automatyczny.
- **Status czujników i segmenty na żywo**: Nawet podczas postoju karta *Pauza* pokazuje aktualny stan sparowanych czujników i kalibracji wysokości, a w trakcie jazdy zbliżające się Strava Live Segments wysuwają się automatycznie u dołu kokpitu (zob. rozdział 5.3).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_auto_paused.png"><img src="../img/01_auto_paused.png" width="240" alt="Autopauza i segment na żywo" /></a>
  <br/><sub><em>Baner Autopauzy i podgląd segmentu na żywo w kokpicie</em></sub>
</td>
</tr>
</table>

---

[Następny rozdział: Czujniki i sprzęt](02-sensors-dual-protocol.md) | [Powrót do spisu treści](index.md)
