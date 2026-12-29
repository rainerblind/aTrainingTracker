# Capitolo 7: Fisiologia, zone di allenamento e analisi delle prestazioni

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 Modello Coggan a 7 zone, FTP, CP e W'

Una gestione scientifica dell'allenamento richiede soglie fisiologiche accurate. In **Profilo e zone** (dentro **Forma e fisiologia**) personalizzi le tue zone di potenza e frequenza cardiaca:

- **Potenza di soglia funzionale (FTP)**: Base per le 7 zone Coggan (da *Z1 Recupero* attraverso *Z4 Soglia* fino a *Z6/Z7 Capacità anaerobica*).
- **Critical Power (CP) e capacità di lavoro anaerobico (W')**:
  - `CP`: Soglia di potenza aerobica sostenibile nel tempo in watt.
  - `W'`: La tua riserva energetica anaerobica finita sopra CP in kilojoule (kJ).
  - **Calcolatore 2 punti CP e W' integrato**: Inserisci due prove massimali (all-out) per calcolare algebricamente CP e W'.
- **Zone di frequenza cardiaca**: Calcolo automatico secondo Karvonen considerando frequenza cardiaca a riposo e massima.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_training_zones.png"><img src="../img/07_training_zones.png" width="240" alt="Modello di potenza Coggan a 7 zone" /></a>
  <br/><sub><em>Configurazione delle zone di potenza Coggan in Profilo e zone</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 Metriche scientifiche e istogrammi delle zone

Durante e dopo l'allenamento, **aTrainingTracker** calcola metriche di fisiologia sportiva avanzate e istogrammi di distribuzione ad alta risoluzione:

- **Potenza ponderata ($\text{WP}$)**: Potenza ponderata che rappresenta fedelmente il costo fisiologico degli sforzi irregolari (scatti, salite, discese).
- **Intensità relativa ($\text{RI}$)**: Rapporto tra WP e la tua FTP attuale ($\text{RI} = \text{WP} / \text{FTP}$).
- **Carico di allenamento ($\text{Load}$)**: Misura della dose fisiologica complessiva della sessione:
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Batteria anaerobica Skiba ($W'_{\text{bal}}$)**: Mostra in tempo reale quanti kilojoule di riserva anaerobica restano disponibili e quanto rapidamente si ricaricano sotto CP.
- **Fattore di efficienza ($\text{EF}$) e disaccoppiamento aerobico ($\text{Pw:Hr}$)**: Rapporto tra potenza e frequenza cardiaca. Una deriva $\text{Pw:Hr} > 5\%$ segnala affaticamento cardiovascolare.
- **Istogrammi di potenza e FC**: Nella scheda **Zone** puoi passare in ogni momento tra *Barra*, *Colonne* e *Istogramma* dettagliato per leggere la distribuzione esatta del tempo per intensità.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_power_distribution.png"><img src="../img/07_power_distribution.png" width="240" alt="Distribuzione potenza e frequenza cardiaca" /></a>
  <br/><sub><em>Istogrammi delle zone cardio e potenza nella scheda Zone</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 Carico di allenamento e forma (Training Load & Form)

Il monitoraggio integrato **Carico di allenamento e forma** modella l'evoluzione della tua condizione nel tempo secondo il modello impulso-risposta di Banister:

- **Fitness (42g)**: Carico di allenamento smussato esponenzialmente negli ultimi 42 giorni (curva blu).
- **Fatica (7g)**: Fatica acuta accumulata negli ultimi 7 giorni (curva rosa).
- **Forma (bilanciamento)**: Differenza tra Fitness e Fatica ($\text{Form} = \text{Fitness} - \text{Fatigue}$, curva arancione). Un valore positivo indica brillantezza ottimale per la gara.
- **Rapporto di carico (ACWR)** e **tasso di incremento settimanale**: Proteggono dal sovrallenamento e guidano il tapering verso gli appuntamenti chiave.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_telemetry_charts.png"><img src="../img/07_telemetry_charts.png" width="240" alt="Carico di allenamento e forma" /></a>
  <br/><sub><em>Curve di andamento di Fitness, Fatica e Forma</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 HRV, DFA α1 live e prontezza mattutina

Dalla versione 5.0.0, **aTrainingTracker** offre una suite completa dedicata alla variabilità della frequenza cardiaca per la gestione della soglia aerobica e del recupero giornaliero:

- **Streaming degli intervalli RR battito per battito**: Si consiglia una fascia toracica ECG priva di smoothing interno (es. *Polar H10*, *Polar H9*, *Garmin HRM-Dual / Pro / Pro Plus*). I sensori con filtraggio firmware vengono rilevati automaticamente con apposito avviso.
- **Riquadri live (`DFA α1`, `rMSSD`, `SDNN`, `Art. %`)**:
  - **DFA α1** è calcolato su una finestra mobile di 2 minuti (aggiornata ogni 5 secondi) e **rMSSD** su 60 secondi.
  - La **barra a 3 zone** mostra subito il carico autonomico: **Base Aerobica > 0,75** (verde, Zona 2), **Transizione di Soglia 0,50–0,75** (arancione, Zona 3) e **Alta Intensità / Anaerobico < 0,50** (rosso, Zona 4).
  - La soglia artefatti configurabile (predefinita `5,0 %`, regolabile `3,0 %–5,0 %`) esclude automaticamente le finestre rumorose.
- **Scheda HRV (DFA α1) e test di soglia guidato**:
  - In **Profilo e zone → HRV (DFA α1)** imposti le soglie `T1` (`0,75`) e `T2` (`0,50`) e lo stile dei riquadri.
  - Avvia tramite **Avvia test di soglia guidato** un **Test a gradini progressivi** (gradini da 3 o 4 minuti) oppure un **Test su rampa continua** (corretto per MRT) per Ciclismo (watt) o Corsa (passo). Non appena DFA α1 rimane sotto `0,45` per 60 s, `HRVT1` e `HRVT2` vengono determinati in modo submassimale senza arrivare a esaurimento.
- **Controllo HRV mattutino e Health Connect**:
  - Misura 60 s o 120 s a riposo al risveglio (fascia ECG o PPI ottico di *Polar Verity Sense* in una baseline ottica separata, con estensione automatica in presenza di artefatti di movimento), abbinabile a **Sonno e benessere mattutino** (durata e qualità del sonno, energia, sensazione muscolare e tag di contesto).
  - In **Tendenza prontezza VFC** confronti la media mobile a 7 giorni con il corridoio SWC a 60 giorni. Facoltativamente l'app importa in locale HRV notturna a riposo, FC a riposo e sonno da **Android Health Connect**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_hrv_dfa_a1.png"><img src="../img/07_hrv_dfa_a1.png" width="240" alt="Zone HRV (DFA α1) e test di soglia" /></a>
  <br/><sub><em>Scheda HRV (DFA α1) in Profilo e zone con barra a 3 zone e test guidato</em></sub>
</td>
</tr>
</table>

---

[Capitolo precedente: Percorsi preferiti](06-automatic-route-clustering.md) | [Capitolo successivo: Analisi post-allenamento e Periodi](08-workout-aftermath-periods.md) | [Torna all'indice](index.md)
