# Capitolo 1: Avvio rapido e primo allenamento

[Deutsch](../de/01-quick-start.md) | [English](../en/01-quick-start.md) | [Español](../es/01-quick-start.md) | [Français](../fr/01-quick-start.md) | [Italiano](../it/01-quick-start.md) | [日本語](../ja/01-quick-start.md) | [Nederlands](../nl/01-quick-start.md) | [Polski](../pl/01-quick-start.md) | [Português](../pt/01-quick-start.md)

<a id="quick-start-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.1 La scheda Avvia e selezione dello sport

Quando apri **aTrainingTracker**, parti subito dalla scheda **Avvia**: puoi premere Play immediatamente usando solo lo smartphone oppure collegare sensori esterni dalle prime uscite fino alla maratona o all'Ironman:

- **Barra di stato dei sensori (in alto)**: Ti mostra a colpo d'occhio quali sorgenti interne ed esterne sono attive (tempo trascorso, segnale GPS, altitudine, memoria e, appena connessi, velocità, cadenza, frequenza cardiaca e potenza).
- **Luoghi preferiti**: Se inizi un allenamento in un punto di riferimento salvato (es. *«Casa rilevato»*), l'app calibra automaticamente l'altimetro barometrico sulla quota reale memorizzata.
- **Ricerca sensori (`Ricerca`)**: Se hai già associato sensori ANT+ o Bluetooth LE, l'app avvia automaticamente la scansione all'apertura. Con **Ricerca** puoi avviare una nuova ricerca in qualsiasi momento.
- **Avvia allenamento**: Tocca il grande pulsante blu **Play** per iniziare la registrazione.
  - *Autorizzazioni:* Al primo avvio, l'app richiede passo dopo passo i permessi necessari: **Posizione** (per le tracce GPS), **Notifiche** (per lo stato in corso), **Dispositivi nelle vicinanze / Bluetooth** (se hai sensori BLE), **Posizione in background («Consenti sempre»)** e l'esenzione dall'**Ottimizzazione batteria** così Android non interrompe le uscite lunghe a schermo spento.
- **Tipi di sport (`Corsa`, `Bici`, `Altro`)**: Finché sono attivi solo il GPS o una fascia cardio, lo sport resta su *Altro*. Appena si collega un sensore da ciclismo (velocità, cadenza o potenza), l'app passa automaticamente a **Bici**; con un sensore da corsa passa a **Corsa**. Puoi comunque toccare qualsiasi sport manualmente in ogni momento.
- **Seleziona percorso (in basso)**: Carica facoltativamente una traccia GPX dai file o dalla cronologia per la navigazione su mappa e profilo altimetrico.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_control_tracking.png"><img src="../img/01_control_tracking.png" width="240" alt="Scheda Avvia e selezione sport" /></a>
  <br/><sub><em>La scheda Avvia prima dell'inizio della registrazione</em></sub>
</td>
</tr>
</table>

---

<a id="live-cockpit-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.2 Cockpit live e avvio rapido

Scorri verso sinistra (o tocca **Standard**, **Potenza**, **Mappa** o **Giri** nella barra in alto) per accedere alle viste di telemetria dal vivo:

- **Riquadri chiari con mini-grafici**: Mostra tempo attivo, distanza, ora, velocità, cadenza, frequenza cardiaca e potenza, ciascuno con grafico a 5 minuti (*sparkline*) e barra indicatore di zona colorata.
- **Avvio diretto dal cockpit**: Se entri nel cockpit prima di aver avviato la registrazione, un banner compatto **Non avviato** con pulsante **Avvia** ti permette di partire subito senza tornare alla scheda *Avvia*.
- **Overlay radar, luce posteriore e campanello**: Un pannello laterale opzionale mostra i veicoli in avvicinamento. In basso restano sempre a portata di pollice il **pulsante rapido della luce posteriore radar** (con radar compatibile collegato) e il pulsante arancione del **campanello** (tocco breve per un singolo rintocco, pressione prolungata per suono continuo).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_cockpit_standard.png"><img src="../img/01_cockpit_standard.png" width="240" alt="Cockpit live Standard" /></a>
  <br/><sub><em>Cockpit attivo con barre di zona, grafici, radar e campanello</em></sub>
</td>
</tr>
</table>

---

<a id="starting-and-pausing-workouts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.3 Pausa automatica, pausa manuale e arresto

Durante l'uscita, **aTrainingTracker** gestisce automaticamente semafori e soste:

- **Pausa automatica (`Pausa automatica`)**: Appena ti fermi e la velocità scende sotto la soglia impostata, l'app attiva la **Pausa automatica** e ferma il tempo attivo. Nel cockpit appare un banner giallo; se vuoi continuare a registrare da fermo, tocca **Riprendi ora**.
- **Mettere in pausa manualmente**: Per sospendere la sessione manualmente, passa alla prima scheda a sinistra (chiamata **Segui** durante l'attività) e tocca il grande pulsante **Pausa**.
- **Riprendi o ferma (`Ferma`)**: In pausa, la prima scheda si chiama **Pausa** e mostra due grandi pulsanti affiancati:
  - **Riprendi (Play)**: Riprende la registrazione attiva.
  - **Ferma (Quadrato)**: Termina l'allenamento, salva subito la sessione nel database SQLite locale e avvia l'eventuale esportazione automatica.
- **Stato sensori e segmenti live**: Anche in pausa, la scheda *Pausa* continua a mostrare i sensori collegati e la quota calibrata; su strada, gli Strava Live Segments compaiono inoltre automaticamente nella parte bassa del cockpit (vedi Capitolo 5.3).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_auto_paused.png"><img src="../img/01_auto_paused.png" width="240" alt="Pausa automatica e segmento live" /></a>
  <br/><sub><em>Banner Pausa automatica e anteprima segmento live nel cockpit</em></sub>
</td>
</tr>
</table>

---

[Capitolo successivo: Sensori e hardware](02-sensors-dual-protocol.md) | [Torna all'indice](index.md)
