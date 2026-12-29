# Rozdział 3: Sprzęt i macierz czujników

[Deutsch](../de/03-equipment-sensor-matrix.md) | [English](../en/03-equipment-sensor-matrix.md) | [Español](../es/03-equipment-sensor-matrix.md) | [Français](../fr/03-equipment-sensor-matrix.md) | [Italiano](../it/03-equipment-sensor-matrix.md) | [日本語](../ja/03-equipment-sensor-matrix.md) | [Nederlands](../nl/03-equipment-sensor-matrix.md) | [Polski](../pl/03-equipment-sensor-matrix.md) | [Português](../pt/03-equipment-sensor-matrix.md)

<a id="equipment-management"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.1 Zarządzanie rowerami i butami do biegania

Dla sportowców korzystających z kilku rowerów (szosowy, gravel, MTB, czasowy) lub różnych par butów biegowych **aTrainingTracker** oferuje centralne zarządzanie w sekcji **Sprzęt** (*Rowery i buty*):

- **Rowery**: Zapisz każdy rower z własną nazwą, przypisanymi dyscyplinami (np. *Rower*, *MTB*, *Time Trial*), opcjonalnym identyfikatorem sprzętu Strava oraz powiązanymi czujnikami.
- **Buty do biegania (*Buty*)**: Zarządzaj swoją rotacją obuwia według modelu i dyscypliny.
- **Pełna historia użycia**: Aplikacja automatycznie sumuje łączny dystans, czas aktywny, przewyższenia, liczbę treningów oraz daty pierwszego i ostatniego użycia.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_bikes.png"><img src="../img/03_equipment_bikes.png" width="240" alt="Zarządzanie rowerami w garażu" /></a>
  <br/><sub><em>Przegląd rowerów z łącznym przebiegiem i godzinami</em></sub>
</td>
</tr>
</table>

---

<a id="sensor-to-gear-matrix"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.2 Macierz czujników i sprzętu

Jeśli na poszczególnych rowerach masz zamontowane dedykowane mierniki mocy lub czujniki prędkości, nie musisz niczego przestawiać przed wyjściem:

- **Automatyczne rozpoznawanie**: Przypisz czujniki na stałe do konkretnego roweru lub pary butów (w szczegółach czujnika albo bezpośrednio w **Macierzy czujników**). Gdy tylko **aTrainingTracker** odbierze sygnał tego czujnika, automatycznie wybierze odpowiedni sprzęt.
- **Brak pomyłek w przebiegu**: Skutecznie zapobiega doliczaniu kilometrów z jazdy MTB do roweru szosowego lub startowych butów asfaltowych.
- **Synchronizacja ze Strava**: Podczas automatycznego przesyłania aktywność trafia od razu z właściwym sprzętem przypisanym na Strava.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_shoes.png"><img src="../img/03_equipment_shoes.png" width="240" alt="Buty biegowe i przypisanie sportów" /></a>
  <br/><sub><em>Zarządzanie butami i przypisanie do dyscyplin</em></sub>
</td>
</tr>
</table>

---

<a id="wheel-sensors-guidance"></a>

## 3.3 Dlaczego warto używać 1 lub 2 czujników koła oprócz GPS?

Współczesne smartfony mają GPS, ale sygnał satelitarny podlega opóźnieniom filtrowania, tłumieniu pod koronami drzew i odbiciom wielodrogowym. Połączenie fizycznych czujników prędkości koła (przez ANT+ lub Bluetooth LE) daje wyraźną przewagę:

- **1 czujnik koła + GPS**:
  - **Prędkość bez opóźnień**: Natychmiastowa reakcja podczas przyspieszeń i sprintów bez wygładzania GPS.
  - **Nawigacja zliczeniowa (Dead Reckoning)**: Dokładny pomiar prędkości i dystansu pod gęstymi drzewami, w tunelach, między wysokimi budynkami i na górskich serpentynach.
  - **Precyzyjne nachylenie na żywo (%)**: Połączenie natychmiastowej prędkości koła ze zmianą wysokości barometrycznej daje stabilne i szybkie wskazanie nachylenia.
- **2 czujniki koła (przednie + tylne) + GPS**:
  - **Pośrednie monitorowanie ciśnienia w oponach (iTPMS)**: Spadek ciśnienia zmniejsza efektywny promień toczenia, przez co dane koło obraca się względnie szybciej. Porównując obroty przedniego i tylnego koła w oknie 150–250 m, aplikacja wcześnie wykrywa powolną utratę powietrza (z rozróżnieniem koła przedniego i tylnego).
  - **Niezależna kalibracja obwodu**: GPS automatycznie kalibruje oba koła osobno pod rzeczywistym obciążeniem.
  - **Wieloczujnikowa fuzja odometrii**: Nadmiarowe dane utrzymują ciągłość dystansu nawet przy chwilowym zaniku sygnału lub słabszej baterii jednego czujnika.
- **Znaczniki pozycji w macierzy**: W Macierzy czujników czujniki prędkości koła mają kompaktową plakietkę pozycji (**P** dla przedniego koła, **T** dla tylnego koła). Dotknięcie komórki otwiera okno wyboru, a wbudowane zabezpieczenia chronią przed zdublowaniem pozycji w tym samym rowerze.

---

[Poprzedni rozdział: Czujniki i sprzęt](02-sensors-dual-protocol.md) | [Następny rozdział: Kokpit na żywo i karty](04-live-cockpit-tabs.md) | [Powrót do spisu treści](index.md)
