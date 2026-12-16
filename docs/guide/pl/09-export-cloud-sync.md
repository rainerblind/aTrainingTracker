# Rozdział 9: Suwerenność danych, eksport i synchronizacja w chmurze

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 W 100% lokalna baza SQLite, Open Source i Free Core

**aTrainingTracker** opiera się na bezkompromisowej prywatności, przejrzystości open-source (GPLv3) i pełnej niezależności cyfrowej:

- **Brak przymusu konta**: Nie musisz zakładać konta, podawać adresu e-mail ani zapamiętywać haseł.
- **Pełne przechowywanie lokalne**: Wszystkie treningi, punkty śladu, kalibracje czujników i dane sprzętu pozostają w standardowej bazie danych SQLite w Twoim smartfonie.
- **Przejrzysty model Free Core i Supporter**: Rejestrowanie treningów, mapy, wszystkie wbudowane czujniki smartfona (GPS, ATT-Fused, barometr), 1 zewnętrzny czujnik BLE/ANT+ oraz eksport offline (GPX/TCX/FIT) są w 100% darmowe i bez reklam. Opcjonalne progi *Supporter* („płać, ile chcesz”) odblokowują nielimitowaną liczbę czujników zewnętrznych i bezpośrednio finansują dalszy rozwój.
- **Import dotychczasowych treningów**: W **Eksport, import i kopia** zaimportujesz historyczne aktywności (`.fit`, `.tcx`, `.gpx`, zbiorcze archiwa Strava) oraz pełne kopie `.attbackup` prosto do lokalnej bazy.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_backup_sync_tab.png"><img src="../img/09_backup_sync_tab.png" width="240" alt="Przegląd Eksport, import i kopia" /></a>
  <br/><sub><em>Ekran Eksport, import i kopia w menu</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 Otwarte formaty plików i eksport surowych plików sidecar Polar

Twoje dane są w pełni przenośne i można je elastycznie eksportować w oknie **Eksport**:

- **`.fit` (Flexible and Interoperable Data Transfer)**: Binarny standard Garmin/Dynastream zawierający pełną telemetrię czujników (moc, kadencja, balans, tętno, dynamika biegu).
- **`.tcx` (Training Center XML)**: Format XML z międzyczasami okrążeń i punktami GPS.
- **`.gpx` (GPS Exchange Format)**: Uniwersalny standard dla serwisów mapowych i nawigacji.
- **`Golden Cheetah JSON`**: Bezpośrednia zgodność z otwartym programem analitycznym Golden Cheetah.
- **`.csv`**: Tabelaryczny eksport surowych danych do własnych analiz w arkuszach lub Pythonie.
- **Eksport surowych plików sidecar (`.polar_raw.csv.gz` i `.phone_raw.csv.gz`)**: Szybkie surowe strumienie Polar PMD (np. IMU 200 Hz, EKG/RR) oraz opcjonalne surowe czujniki telefonu (IMU, barometr, GNSS) zapisywane są skompresowane w osobnych plikach sidecar bez powiększania bazy SQLite. W *Ustawienia eksperckie* wybierasz czas przechowywania (*Wyłączone*, *7 dni*, *30 dni*, *Zachowaj wszystkie*) i w razie potrzeby eksportujesz pliki `.polar_raw.csv.gz` wprost do folderu Pobrane.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_fit_export.png"><img src="../img/09_fit_export.png" width="240" alt="Ustawienia formatów eksportu" /></a>
  <br/><sub><em>Wybór aktywnych formatów wyjściowych w oknie Eksport</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 Automatyczne kopie zapasowe (Dropbox / Dysk Google), Health Connect i Strava

Zabezpiecz swoją historię treningów przed utratą telefonu i łącz zewnętrzne usługi wyłącznie na własnych zasadach:

- **Automatyczne kopie w chmurze**: Skonfiguruj cykliczne kopie (np. codzienne) bezpośrednio na własne konto **Dropbox** lub **Dysk Google**.
- **Ochrona transmisji komórkowej**: Ogranicz wysyłanie kopii w chmurze wyłącznie do aktywnego połączenia Wi-Fi.
- **Android Health Connect (opcjonalnie i lokalnie)**: Opcjonalnie eksportuj ukończone treningi i telemetrię do Health Connect albo lokalnie importuj nocne spoczynkowe HRV, tętno spoczynkowe i sen do trendów gotowości — dane nie opuszczają urządzenia.
- **Synchronizacja ze Strava**: Połącz konto Strava, aby automatycznie wysyłać zapisane treningi (z opcją dodania zwięzłego podsumowania ruchu radarowego w opisie aktywności).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_dropbox_backup.png"><img src="../img/09_dropbox_backup.png" width="240" alt="Konfiguracja kopii w Dropbox" /></a>
  <br/><sub><em>Automatyczna kopia zapasowa bazy danych w Dropbox</em></sub>
</td>
</tr>
</table>

---

[Poprzedni rozdział: Analiza potreningowa i Okresy](08-workout-aftermath-periods.md) | [Powrót do spisu treści](index.md)
