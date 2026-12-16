# Chapitre 9 : Souveraineté des données, exportation et synchronisation cloud

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 Souveraineté SQLite 100 % locale, Open Source et Free Core

**aTrainingTracker** repose sur une confidentialité stricte, une transparence open-source (GPLv3) et une maîtrise complète de vos données :

- **Aucun compte obligatoire** : Pas d'inscription, aucune adresse e-mail demandée et aucun mot de passe requis.
- **Stockage intégralement local** : Toutes vos séances, points GPS, étalonnages de capteurs et données d'équipement restent stockés dans une base SQLite standard sur votre smartphone.
- **Modèle transparent Free Core et Supporter** : L'enregistrement des entraînements, les cartes, tous les capteurs internes du téléphone (GPS, ATT-Fused, baromètre), 1 capteur externe BLE/ANT+ et l'exportation hors ligne (GPX/TCX/FIT) sont 100 % gratuits et sans publicité. Les formules optionnelles *Supporter* à prix libre débloquent un nombre illimité de capteurs externes et financent directement le développement.
- **Importation d'historique** : Sous **Export, import et sauvegarde**, importez vos activités existantes (`.fit`, `.tcx`, `.gpx`, archives Strava complètes) ainsi que vos sauvegardes `.attbackup` directement dans votre base locale.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_backup_sync_tab.png"><img src="../img/09_backup_sync_tab.png" width="240" alt="Vue Export, import et sauvegarde" /></a>
  <br/><sub><em>Écran Export, import et sauvegarde dans le menu</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 Formats ouverts et fichiers sidecar bruts Polar

Vos données restent portables à tout moment via la boîte de dialogue **Exportation** :

- **`.fit` (Flexible and Interoperable Data Transfer)** : Standard binaire Garmin/Dynastream incluant toute la télémétrie capteurs (puissance, cadence, équilibre, fréquence cardiaque, dynamique de course).
- **`.tcx` (Training Center XML)** : Format XML conservant tours intermédiaires et traces GPS.
- **`.gpx` (GPS Exchange Format)** : Standard universel pour outils cartographiques et compteurs GPS.
- **`Golden Cheetah JSON`** : Compatibilité directe avec le logiciel d'analyse open-source Golden Cheetah.
- **`.csv`** : Export tabulaire brut pour vos propres analyses sous tableur ou Python.
- **Export sidecar brut (`.polar_raw.csv.gz` et `.phone_raw.csv.gz`)** : Les flux haute fréquence Polar PMD (ex. IMU 200 Hz, ECG/RR) ainsi que les capteurs bruts optionnels du téléphone (IMU, baromètre, GNSS) sont compressés dans des fichiers sidecar séparés sans alourdir la base SQLite. Dans *Paramètres d'expert*, réglez la rétention (*Désactivé*, *7 jours*, *30 jours*, *Tout garder*) et exportez les `.polar_raw.csv.gz` directement vers Téléchargements si nécessaire.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_fit_export.png"><img src="../img/09_fit_export.png" width="240" alt="Configuration des formats d'exportation" /></a>
  <br/><sub><em>Choix des formats de sortie actifs dans Exportation</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 Sauvegardes automatiques (Dropbox / Google Drive), Health Connect et Strava

Protégez votre historique sportif contre la perte d'appareil et connectez des services externes uniquement selon vos choix :

- **Sauvegardes cloud automatisées** : Planifiez des sauvegardes régulières (ex. quotidiennes) vers votre espace personnel **Dropbox** ou **Google Drive**.
- **Protection Wi-Fi** : Limitez les transferts cloud aux connexions Wi-Fi actives pour préserver votre forfait mobile.
- **Android Health Connect (optionnel et local)** : Exportez en option vos séances terminées et leur télémétrie vers Health Connect ou importez localement VRC nocturne au repos, FC de repos et sommeil pour vos tendances de récupération — vos données ne quittent pas l'appareil.
- **Synchronisation Strava** : Reliez votre compte Strava pour téléverser automatiquement vos séances après enregistrement (avec ajout optionnel d'un résumé compact du trafic radar dans la description de l'activité).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_dropbox_backup.png"><img src="../img/09_dropbox_backup.png" width="240" alt="Configuration sauvegarde Dropbox" /></a>
  <br/><sub><em>Configuration de sauvegarde automatique vers Dropbox</em></sub>
</td>
</tr>
</table>

---

[Chapitre précédent : Analyse post-séance et Périodes](08-workout-aftermath-periods.md) | [Retour au sommaire](index.md)
