# Capitolo 2: Sensori, dispositivi e doppia connettività (BLE e ANT+)

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Associazione di sensori Bluetooth LE e ANT+

**aTrainingTracker** integra un motore multiprotocollo per collegare contemporaneamente sensori Bluetooth Low Energy (BLE) e ANT+ nativi:

- **Profili supportati**:
  - Fasce cardio toraciche e sensori ottici (BLE Heart Rate e ANT+ HRM, inclusi intervalli RR battito per battito per HRV / DFA α1)
  - Misuratori di potenza bici (BLE Cycling Power e ANT+ PWR, incluso bilanciamento sinistra/destra)
  - Sensori di cadenza e velocità (BLE CSC e ANT+ BSC)
  - Radar posteriori bici e luci smart (BLE V1/V2 e ANT+ `0x28`/`0x23`)
  - Dinamiche di corsa e footpod (BLE RSC e ANT+ Stride), sensori di temperatura e sensori BLE iTPMS per la pressione degli pneumatici
- **Scansione e gestione**:
  Apri **Tutti i sensori** dal menu laterale (schede *Connessi* / *Associati* / *Conosciuti*). L'app cerca automaticamente i trasmettitori attivi nel raggio d'azione e riprova periodicamente a riconnettere quelli persi. Con l'interruttore attivi o scolleghi ogni sensore all'istante, mentre con `+` associ nuovi dispositivi.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_sensor_pairing.png"><img src="../img/02_sensor_pairing.png" width="240" alt="Associazione e panoramica sensori" /></a>
  <br/><sub><em>Panoramica di tutti i sensori conosciuti e associati</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 Sensori dello smartphone, calibrazione barometrica e Open-Meteo DEM

L'altitudine basata sul solo GPS risente di variazioni atmosferiche e geometriche ($\pm 15\text{--}30\text{ m}$). Se il tuo smartphone dispone di un barometro, **aTrainingTracker** unisce questo sensore di pressione ad alta precisione ai modelli topografici del terreno:

- **Luoghi preferiti**: Salva punti di riferimento fissi (come casa tua o la partenza del tuo giro abituale) con la quota reale nota. Nell'elenco mostrano **anteprime mappa ingrandite 175×120 dp**. Quando inizi una sessione lì, l'app calibra automaticamente l'altimetro barometrico senza deriva iniziale.
- **Calibrazione manuale**: In ogni momento puoi aprire il pannello **Calibra altitudine** dal menu o dall'icona quota, inserire l'altitudine reale e salvare eventualmente il punto tra i luoghi preferiti.
- **Open-Meteo DEM e sorgenti di backup**: Accanto a barometro, GPS e Google Fused Location, la sorgente *Altitudine topografica (DEM)* confronta la tua posizione con i modelli digitali di elevazione memorizzati localmente nei percorsi o consultati online tramite **Open-Meteo**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_altitude_calibration.png"><img src="../img/02_altitude_calibration.png" width="240" alt="Calibrazione barometrica altitudine" /></a>
  <br/><sub><em>Finestra di calibrazione manuale e per posizione di riferimento</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 Priorità dei sensori, protezione da cadute e stato batteria

Quando più sensori forniscono lo stesso dato (es. potenza via BLE e ANT+, oppure velocità da sensore ruota rispetto al GPS):

1. **Il sensore fisico batte il GPS**: Il conteggio diretto della rotazione ruota ha sempre priorità rispetto alla velocità satellitare (fondamentale in galleria e nei boschi fitti), con autocalibrazione continua della circonferenza tramite GNSS.
2. **Passaggio senza interruzioni (*Failover*)**: Se un collegamento radio cade temporaneamente, il protocollo alternativo, **ATT-Fused** o il GPS interno subentrano all'istante senza lasciare buchi nella traccia.
3. **Vista doppio protocollo e batteria**: In **Tutti i sensori** distingui subito i sensori BLE (riquadri blu, es. *Assioma Duo*, *Garmin Varia RTL515*, *Polar H10*), i sensori ANT+ nativi (riquadri neri, es. *Magene S3+*) e le sorgenti interne o fuse (*ATT-Fused*), completi di percentuale batteria e ultimo contatto.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_dual_protocol.png"><img src="../img/02_dual_protocol.png" width="240" alt="Lista sensori doppio protocollo e batteria" /></a>
  <br/><sub><em>Sensori BLE e ANT+, ATT-Fused, radar e livello batteria</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 Radar posteriore bici e luce smart (BLE V1/V2 e ANT+)

Dalla versione 5.0.0, **aTrainingTracker** integra il supporto completo per radar posteriori da ciclismo e luci smart (es. Garmin Varia, Magene, Bryton, Wahoo):

- **Connettività a doppio protocollo**: Collega i radar sia via **Bluetooth LE** (telemetria V1 e 2D **V2** con dimensione del veicolo e distanza laterale di sorpasso, incluso avviso diretto di associazione Bluetooth se un radar V2 opera in modalità V1) sia nativamente via **ANT+** (profilo Bike Radar `0x28` e profilo luce `0x23`).
- **Sovrapposizione visiva radar (`RadarEdgeOverlay`)**:
  - **Barra compatta**: Striscia laterale sottile lungo il bordo sinistro o destro con indicatori colorati per livello di pericolo.
  - **Smart Overlay**: Mostra i veicoli sul bordo per radar 1D e sull'intera larghezza 2D della corsia per radar V2 — selezionabile come **Badge compatto** o **Vista dall'alto** con sagome (veicolo leggero, auto, camion/autobus), distanza e velocità di avvicinamento.
  - **Visualizzazione strada libera**: Configurabile su *Barra sottile*, *Solo badge* o *Nascondi autom. (3s)*.
- **Avvisi sonori, aptici e sospensione rapida**:
  - Modalità di avviso configurabili (*Tutti*, *Avvicinamento*, *Solo veloci ≥ 30 km/h*, *Muto*), **Panning audio stereo 3D** opzionale in cuffia (circolazione a destra/sinistra, segnale discreto di cambio corsia, tonalità adattiva alla velocità), amplificazione altoparlante e vibrazione aptica.
  - **Sospensione audio radar**: Dal menu rapido puoi silenziare i segnali per *15 min*, *30 min*, *Solo minacce elevate* o *Silenzia per il resto dell'uscita*. **Sincronizzazione audio modalità gruppo** e **Filtro intelligente traffico urbano** evitano avvisi ripetitivi in gruppo o nel traffico lento.
- **Controllo luce posteriore e luce di stop**:
  - Apri **Luce posteriore radar** per scegliere tra *Manuale*, *Modo fisso* (accensione/spegnimento automatici con l'allenamento) e *Automatico* (si adatta a luce diurna, gallerie, crepuscolo e traffico), oltre alle modalità *Spento (Solo radar)*, *Fisso*, *Gruppo*, *Flash diurno* e *Flash notturno*.
  - **Modalità StVZO**: Disattiva automaticamente i lampeggi sulle luci conformi StVZO.
  - **Luce di stop per decelerazione**: Aumenta la luminosità della luce posteriore per 2,0 s in caso di frenata decisa rilevata da IMU/GPS dello smartphone (ignorata automaticamente sui radar con sensore di frenata hardware come RearVue 820).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_radar_light_sheet.png"><img src="../img/02_radar_light_sheet.png" width="240" alt="Smart Overlay radar e controllo luce posteriore" /></a>
  <br/><sub><em>Smart Overlay 2D radar con pannello luce posteriore e sospensione audio</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Ecosistema Polar H10 e Verity Sense

Per **Polar H10** (fascia toracica ECG) e **Polar Verity Sense** (sensore ottico da braccio/nuoto), **aTrainingTracker** offre un'integrazione nativa profonda (Android 13+ per memoria offline e IMU live):

- **Backup su memoria flash offline e recupero automatico**: Attiva **Registrazione di backup** nelle impostazioni del sensore per registrare direttamente nella memoria flash interna (FC + intervalli RR su Polar H10; FC ottica a 1 Hz su Polar Verity Sense). Dopo interruzioni BLE o sessioni in piscina senza telefono a bordo vasca, l'app colma automaticamente gli intervalli mancanti al termine; se la sincronizzazione immediata non riesce, nella schermata post-allenamento appare un pulsante (**Sincronizza ora**) per recuperare i dati in seguito.
- **Dinamiche di corsa e cadenza IMU a 200 Hz live**: Su una singola connessione Polar, **Polar H10** trasmette i dati dell'accelerometro toracico a **200 Hz** per stimare cadenza di corsa dal vivo e **Dinamiche di corsa** (*Oscillazione verticale*, *Tempo contatto suolo*, *Bilanciamento TCS S/D*, *Lunghezza passo* e *Rapporto verticale*) senza footpod separato. **Polar Verity Sense** fornisce la cadenza dal vivo tramite IMU (ACC/GYRO) in modalità sensore blu.
- **Modalità nuoto Polar Verity Sense**: Registra gli allenamenti in vasca direttamente nella modalità nuoto del Verity Sense. A fine nuotata premi il pulsante del sensore per tornare al LED blu e sincronizza frequenza cardiaca e tempi di virata direttamente nel tuo allenamento (vedi anche Capitolo 8.2).

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 Odometria 3D ATT-Fused ed EKF barometrico

Il sensore virtuale 3D **ATT-Fused** unifica odometria orizzontale e fusione verticale di quota e pendenza in un'unica sorgente configurabile:

- **Fusione posizione e velocità (EKF a 5 stati)**: Fonde **posizioni GNSS**, **sensori ruota** associati (con **autocalibrazione continua della ruota** su GNSS) e il **giroscopio 3D** dello smartphone per una traccia continua in galleria, canyon urbani e boschi fitti.
- **Fusione quota e pendenza (Filtro di Kalman verticale)**: Combina **Altitudine barometrica**, **Altitudine topografica (DEM)** (cache locale dei percorsi e Open-Meteo), **Altitudine GPS** per la correzione della deriva a lungo termine e **accoppiamento alla velocità** (blocco da fermo e $\mathrm{d}h = g \cdot \mathrm{d}s$), azzerando il dislivello fantasma da fermo e mantenendo la pendenza reattiva.
- **Controllo granulare**: Tocca **ATT-Fused** dentro **Tutti i sensori** per attivare o disattivare separatamente le sezioni *Posizione e velocità* e *Quota e pendenza* o ciascun ingresso.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_att_fused_config.png"><img src="../img/02_att_fused_config.png" width="240" alt="Configurazione 3D ATT-Fused" /></a>
  <br/><sub><em>Configurazione di ATT-Fused (Posizione, velocità, quota e pendenza)</em></sub>
</td>
</tr>
</table>

---

[Capitolo precedente: Avvio rapido](01-quick-start.md) | [Capitolo successivo: Attrezzatura e matrice sensori](03-equipment-sensor-matrix.md) | [Torna all'indice](index.md)
