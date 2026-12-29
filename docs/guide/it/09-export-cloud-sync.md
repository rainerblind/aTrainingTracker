# Capitolo 9: Sovranità dei dati, esportazione e sincronizzazione cloud

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 Sovranità locale in SQLite al 100%, Open Source e Free Core

**aTrainingTracker** si fonda su privacy rigorosa, trasparenza open-source (GPLv3) e pieno controllo digitale:

- **Nessun account obbligatorio**: Non devi registrare alcun profilo, inserire e-mail o ricordare password.
- **Archiviazione interamente locale**: Tutte le sessioni, i punti traccia, le calibrazioni dei sensori e l'attrezzatura restano in un database SQLite standard sul tuo smartphone.
- **Modello trasparente Free Core e Supporter**: Registrazione degli allenamenti, mappe, tutti i sensori interni dello smartphone (GPS, ATT-Fused, barometro), 1 sensore esterno BLE/ANT+ e l'esportazione offline (GPX/TCX/FIT) sono gratuiti al 100% e senza pubblicità. I piani opzionali *Supporter* «paga quanto vuoi» sbloccano sensori esterni illimitati e finanziano direttamente lo sviluppo continuo.
- **Importazione allenamenti esistenti**: Da **Esporta, importa e backup** importi attività storiche (`.fit`, `.tcx`, `.gpx`, archivi massivi Strava) e backup completi `.attbackup` direttamente nel tuo database locale.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_backup_sync_tab.png"><img src="../img/09_backup_sync_tab.png" width="240" alt="Panoramica Esporta, importa e backup" /></a>
  <br/><sub><em>Schermata Esporta, importa e backup nel menu</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 Formati aperti ed esportazione sidecar grezza Polar

I tuoi dati restano sempre portatili attraverso la finestra **Esportazione**:

- **`.fit` (Flexible and Interoperable Data Transfer)**: Standard binario Garmin/Dynastream completo di tutta la telemetria sensori (potenza, cadenza, bilanciamento, frequenza cardiaca, dinamiche di corsa).
- **`.tcx` (Training Center XML)**: Schema XML con parziali giro e punti GPS.
- **`.gpx` (GPS Exchange Format)**: Standard universale per servizi cartografici e navigatori.
- **`Golden Cheetah JSON`**: Compatibilità diretta con la suite desktop open-source Golden Cheetah.
- **`.csv`**: Esportazione tabellare grezza per analisi personalizzate in fogli di calcolo o Python.
- **Esportazione sidecar grezza (`.polar_raw.csv.gz` e `.phone_raw.csv.gz`)**: I dati grezzi ad alta frequenza Polar PMD (es. IMU 200 Hz, ECG/RR) e i sensori grezzi opzionali dello smartphone (IMU, barometro, GNSS) vengono compressi in file sidecar dedicati senza appesantire il database SQLite. In *Impostazioni per esperti* scegli la conservazione (*Disattivato*, *7 giorni*, *30 giorni*, *Conserva tutto*) ed esporti i file `.polar_raw.csv.gz` direttamente in Download quando occorre.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_fit_export.png"><img src="../img/09_fit_export.png" width="240" alt="Impostazioni formati di esportazione" /></a>
  <br/><sub><em>Scelta dei formati di uscita attivi nella finestra Esportazione</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 Backup automatici (Dropbox / Google Drive), Health Connect e Strava

Proteggi il tuo storico sportivo da smarrimento del telefono o reinstallazioni e collega servizi esterni solo alle tue condizioni:

- **Backup cloud automatici**: Pianifica backup regolari (es. giornalieri) direttamente sul tuo spazio **Dropbox** o **Google Drive**.
- **Protezione rete mobile**: Limita i caricamenti cloud alle sole connessioni Wi-Fi attive.
- **Android Health Connect (opzionale e locale)**: Esporta facoltativamente gli allenamenti conclusi e la telemetria verso Health Connect oppure importa localmente HRV notturna a riposo, FC a riposo e sonno per le tendenze di prontezza, senza far uscire i dati dal dispositivo.
- **Sincronizzazione Strava**: Collega il tuo account Strava per caricare automaticamente le sessioni dopo il salvataggio (con opzione per allegare un riepilogo compatto del traffico radar nella descrizione dell'attività).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_dropbox_backup.png"><img src="../img/09_dropbox_backup.png" width="240" alt="Configurazione backup Dropbox" /></a>
  <br/><sub><em>Configurazione del backup automatico su Dropbox</em></sub>
</td>
</tr>
</table>

---

[Capitolo precedente: Analisi post-allenamento e Periodi](08-workout-aftermath-periods.md) | [Torna all'indice](index.md)
