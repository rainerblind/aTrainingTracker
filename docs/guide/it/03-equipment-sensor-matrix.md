# Capitolo 3: Attrezzatura e matrice sensori

[Deutsch](../de/03-equipment-sensor-matrix.md) | [English](../en/03-equipment-sensor-matrix.md) | [Español](../es/03-equipment-sensor-matrix.md) | [Français](../fr/03-equipment-sensor-matrix.md) | [Italiano](../it/03-equipment-sensor-matrix.md) | [日本語](../ja/03-equipment-sensor-matrix.md) | [Nederlands](../nl/03-equipment-sensor-matrix.md) | [Polski](../pl/03-equipment-sensor-matrix.md) | [Português](../pt/03-equipment-sensor-matrix.md)

<a id="equipment-management"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.1 Gestione di biciclette e scarpe da corsa

Per chi utilizza più biciclette (strada, gravel, MTB, cronometro) o ruota diverse scarpe da corsa, **aTrainingTracker** offre una gestione centralizzata in **Attrezzatura** (*Bici e scarpe*):

- **Biciclette (*Bici*)**: Registra ogni bici con nome personalizzato, discipline associate (es. *Bici*, *MTB*, *Time Trial*), eventuale ID attrezzatura Strava e sensori collegati.
- **Scarpe da corsa (*Scarpe*)**: Organizza tutte le tue scarpe da allenamento per modello e disciplina.
- **Storico completo**: L'app somma automaticamente distanza totale, tempo attivo, dislivello positivo, numero di allenamenti e date di primo e ultimo utilizzo.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_bikes.png"><img src="../img/03_equipment_bikes.png" width="240" alt="Gestione biciclette nel garage" /></a>
  <br/><sub><em>Panoramica delle biciclette con chilometri e ore totali</em></sub>
</td>
</tr>
</table>

---

<a id="sensor-to-gear-matrix"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.2 La matrice sensori-attrezzatura

Se hai misuratori di potenza o sensori di velocità dedicati su biciclette diverse, non devi riconfigurare nulla manualmente prima di partire:

- **Rilevamento automatico**: Collega i singoli sensori a una bici o a un paio di scarpe (dalla scheda del sensore o direttamente nella **Matrice sensori**). Appena **aTrainingTracker** riceve il segnale da quel sensore, seleziona automaticamente l'attrezzatura corretta.
- **Zero errori di conteggio**: Impedisce che i chilometri di un giro in MTB finiscano per sbaglio sulla bici da strada o sulle scarpe da gara.
- **Sincronizzazione Strava**: Al caricamento automatico, l'attività viene associata direttamente all'attrezzatura corrispondente su Strava.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_shoes.png"><img src="../img/03_equipment_shoes.png" width="240" alt="Scarpe da corsa e assegnazione sport" /></a>
  <br/><sub><em>Elenco scarpe e associazione delle discipline</em></sub>
</td>
</tr>
</table>

---

<a id="wheel-sensors-guidance"></a>

## 3.3 Perché usare 1 o 2 sensori ruota oltre al GPS?

Gli smartphone moderni dispongono di GPS, ma il segnale satellitare soffre di ritardi di filtraggio, schermatura sotto gli alberi e riflessi multipiatto. Abbinare sensori fisici di velocità alla ruota (via ANT+ o Bluetooth LE) offre vantaggi decisivi:

- **1 sensore ruota + GPS**:
  - **Velocità senza ritardo**: Risposta immediata negli scatti e negli sprint senza latenza di filtraggio GPS.
  - **Navigazione stimata (Dead Reckoning)**: Misura precisa di velocità e distanza sotto alberi fitti, in galleria, tra palazzi alti e nei tornanti alpini.
  - **Pendenza istantanea precisa (%)**: Combinando velocità ruota e variazione barometrica ottieni un valore di pendenza reattivo e stabile.
- **2 sensori ruota (anteriore + posteriore) + GPS**:
  - **Monitoraggio indiretto pressione pneumatici (iTPMS)**: Quando la pressione cala, il raggio effettivo di rotolamento diminuisce e quella ruota gira più velocemente. Confrontando le rotazioni relative tra anteriore e posteriore su una finestra di 150–250 m, l'app segnala precocemente forature lente (distinguendo ruota anteriore e posteriore).
  - **Calibrazione indipendente della circonferenza**: Il GPS calibra automaticamente entrambe le ruote separatamente sotto il peso reale.
  - **Fusione odometrica multisensore**: La ridondanza assicura un calcolo continuo della distanza anche in caso di brevi cali di batteria o segnale radio.
- **Badge di posizione nella matrice**: Nella Matrice sensori i sensori ruota mostrano un badge compatto (**A** per ruota anteriore, **P** per ruota posteriore). Toccando la cella puoi riassegnare o scollegare il sensore; appositi controlli impediscono assegnazioni duplicate sulla stessa bici.

---

[Capitolo precedente: Sensori e hardware](02-sensors-dual-protocol.md) | [Capitolo successivo: Cockpit live e schede](04-live-cockpit-tabs.md) | [Torna all'indice](index.md)
