# Capitolo 8: Analisi post-allenamento, Periodi 2.0 e statistiche annuali

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 Analisi post-sessione dettagliata, azioni header e traffico radar

Dopo il salvataggio della sessione, si apre l'analisi completa organizzata in schede configurabili (**Panoramica**, **Mappa e grafici**, **Zone**, più *Curva di potenza* e *Pause* quando disponibili):

- **Icone di azione unificate nell'intestazione**: In alto a destra, un sottile separatore divide la configurazione globale della vista (**`[Tune]`** – *Aspetto e schede (tutti gli allenamenti)*) dalle azioni per la singola sessione (**`[⇄]`** *Cambia percorso preferito*, **`[Edit]`** *Modifica questo allenamento*, **`[Share]`** *Condividi questo allenamento*).
- **Panoramica e metriche principali**: Durata attiva/totale, distanza, dislivello, WP/RI/Load/VI, EF e Pw:Hr, batteria W', attrezzatura e note a colpo d'occhio.
- **Riepilogo traffico radar (`RadarTrafficSummaryCard`)**: Per le uscite con radar posteriore, una scheda dedicata riepiloga numero di veicoli sorpassanti, densità (*veic/km* e *veic/h*), velocità massima e di avvicinamento, sorpassi ad alto rischio e (con radar V2) distanza laterale minima, sorpassi ravvicinati e quota di mezzi pesanti, inclusi i segnaposto sulla mappa.
- **Levigatura ERTS post-allenamento**: Attivabile in *Impostazioni per esperti → Sensori e GPS*, applica automaticamente dopo il salvataggio una levigatura bidirezionale **Extended Rauch-Tung-Striebel (ERTS)** su traccia GPS e profilo altimetrico per eliminare il rumore senza ritardo di fase.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_workout_detail.png"><img src="../img/08_workout_detail.png" width="240" alt="Panoramica allenamento con icone header e riepilogo traffico radar" /></a>
  <br/><sub><em>Scheda Panoramica con azioni nell'intestazione, metriche e Riepilogo traffico radar</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 Analisi DFA α1 e retrospettiva nuoto

Per gli allenamenti registrati con fascia HRV o in piscina, **aTrainingTracker** mette a disposizione schede diagnostiche dedicate:

- **Grafico DFA α1 a 3 zone (asse Y invertito)**: Nello stack dei grafici, **DFA α1** viene disegnato in `[0,2 – 1,4]` con bande colorate (verde/arancione/rosso) e **asse Y invertito**, così un carico fisiologico maggiore (α1 più basso) sale visivamente verso l'alto proprio come battito e potenza.
- **Grafico a dispersione DFA α1 e soglie**: La scheda **Dinamica delle soglie aerobiche DFA α1** mette in relazione α1 con frequenza cardiaca, potenza o passo con regressione lineare e mirino `T1`/`T2`, affiancata dalle stime validate **HRVT1 / HRVT2** e dalla **Durabilità autonomica** (deriva di DFA α1 tra inizio e fine sessione).
- **Retrospettiva nuoto (`SwimmingSection` e `SwimWorkoutAdjustCard`)**:
  - Attiva lo sport *Nuoto* e la lunghezza vasca predefinita (`25 m`, `50 m`, `25 yd` o *Personalizzato*) in *Impostazioni per esperti → Nuoto e vasca*.
  - Dopo una sessione in piscina (es. sincronizzata da *Polar Verity Sense*), usa la scheda **Impostazioni nuoto** nei dettagli dell'allenamento per cambiare lunghezza vasca o correggere il numero di vasche con **`+`/`-`**, ricalcolando subito distanza totale e passo di nuoto.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_hrv_dfa_aftermath.png"><img src="../img/08_hrv_dfa_aftermath.png" width="240" alt="Grafico DFA α1 con asse Y invertito e scatter plot" /></a>
  <br/><sub><em>Serie temporale DFA α1 a 3 zone (asse Y invertito) e grafico a dispersione</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 Periodi 2.0: viste settimanali, mensili e annuali

Per controllare i cicli di allenamento e i volumi stagionali nel tempo:

- **Aggregazione di calendario**: Passa senza interruzioni tra *Giorni*, *Settimane*, *Mesi* e *Anni* in **Periodi**.
- **Schede settimanali e mensili**:
  - Mostrano totali di durata, distanza e dislivello insieme alle barre giornaliere.
  - La sessione più lunga del periodo è evidenziata con anteprima mappa e dati sintetici.
- **Filtro per sport**: Filtra per ciclismo, corsa o altri sport per isolare il carico di ogni disciplina.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_periods_screen.png"><img src="../img/08_periods_screen.png" width="240" alt="Vista settimanale Periodi 2.0" /></a>
  <br/><sub><em>Vista settimanale con grafico a barre e mappa del percorso</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 Griglia annuale delle attività (*Attività annuale*)

Nella vista annuale, la griglia **Attività annuale** visualizza ogni singolo giorno dell'anno solare a colpo d'occhio:

- **Codifica a colori per sport**:
  - Ogni casella è colorata in base alla disciplina principale del giorno: **Blu** per il ciclismo, **Arancione** per la corsa e **Turchese** per le altre attività.
- **4 livelli di intensità per quartili**:
  - La saturazione riflette il volume del giorno (dal pastello tenue alla tonalità intensa).
- **Motivazione continua**: Premia la costanza e rende immediatamente leggibili blocchi di carico e periodi di recupero.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_yearly_activity_grid.png"><img src="../img/08_yearly_activity_grid.png" width="240" alt="Griglia annuale delle attività" /></a>
  <br/><sub><em>Griglia annuale con codice colore per sport su 4 livelli</em></sub>
</td>
</tr>
</table>

---

[Capitolo precedente: Fisiologia e zone](07-physiology-training-zones.md) | [Capitolo successivo: Sovranità dei dati ed esportazione](09-export-cloud-sync.md) | [Torna all'indice](index.md)
