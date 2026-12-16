# Chapitre 2 : Capteurs, appareils et matériel double protocole (BLE et ANT+)

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Appairage Bluetooth LE et ANT+

**aTrainingTracker** intègre un moteur multiprotocole capable de connecter simultanément vos capteurs Bluetooth Low Energy (BLE) et ANT+ natifs :

- **Profils pris en charge** :
  - Ceintures cardio et brassards optiques (BLE Heart Rate et ANT+ HRM, avec intervalles RR battement par battement pour VRC / DFA α1)
  - Capteurs de puissance vélo (BLE Cycling Power et ANT+ PWR, dont équilibre gauche/droite)
  - Capteurs de cadence et vitesse (BLE CSC et ANT+ BSC)
  - Radars arrière vélo et feux intelligents (BLE V1/V2 et ANT+ `0x28`/`0x23`)
  - Dynamique de course et podomètres (BLE RSC et ANT+ Stride), capteurs de température et capteurs de pression des pneus BLE iTPMS
- **Recherche et gestion** :
  Ouvrez **Tous les capteurs** depuis le menu latéral (onglets *Connectés* / *Appairés* / *Connus*). L'application recherche automatiquement les émetteurs actifs à portée et réessaie périodiquement de reconnecter les capteurs perdus. Utilisez l'interrupteur pour activer ou déconnecter chaque capteur, et le bouton `+` pour ajouter de nouveaux appareils.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_sensor_pairing.png"><img src="../img/02_sensor_pairing.png" width="240" alt="Appairage et vue d'ensemble des capteurs" /></a>
  <br/><sub><em>Liste de tous les capteurs connus et appairés</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 Capteurs du smartphone, étalonnage barométrique et Open-Meteo DEM

L'altitude GPS seule subit des variations atmosphériques et géométriques ($\pm 15\text{--}30\text{ m}$). Si votre smartphone possède un baromètre intégré, **aTrainingTracker** combine ce capteur de pression précis avec des modèles topographiques :

- **Lieux favoris** : Enregistrez des points de départ fixes (votre domicile ou le départ d'un circuit habituel) avec leur altitude réelle connue. Ils affichent des **aperçus cartographiques agrandis de 175×120 dp**. Au démarrage sur place, l'altimètre barométrique est étalonné automatiquement sans dérive initiale.
- **Étalonnage manuel** : Ouvrez à tout moment le panneau **Étalonner l'altitude** depuis le menu ou l'icône d'altitude, saisissez l'altitude de référence et enregistrez le point comme lieu favori si vous le souhaitez.
- **Open-Meteo DEM et sources de secours** : En complément du baromètre, du GPS et de Google Fused Location, la source *Altitude topographique (DEM)* compare votre position aux modèles numériques de terrain mis en cache localement ou récupérés via **Open-Meteo**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_altitude_calibration.png"><img src="../img/02_altitude_calibration.png" width="240" alt="Étalonnage barométrique de l'altitude" /></a>
  <br/><sub><em>Fenêtre d'étalonnage manuel et par lieu de référence</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 Priorité des capteurs, bascule de secours et état des batteries

Lorsque plusieurs capteurs fournissent la même mesure (par exemple puissance en BLE et ANT+, ou vitesse via capteur de roue vs GPS) :

1. **Le capteur matériel prime sur le GPS** : Le comptage direct de rotation sur la roue a toujours priorité sur la vitesse satellite (indispensable en tunnel ou sous couvert forestier dense), avec étalonnage automatique continu de la circonférence par GNSS.
2. **Bascule sans coupure (*Failover*)** : Si un signal radio décroche temporairement, l'autre protocole, **ATT-Fused** ou le GPS interne prend instantanément le relais sans aucun trou dans votre trace.
3. **Vue double protocole et batterie** : Dans **Tous les capteurs**, identifiez d'un regard les capteurs BLE (pastilles bleues, ex. *Assioma Duo*, *Garmin Varia RTL515*, *Polar H10*), ANT+ natifs (pastilles noires, ex. *Magene S3+*) et internes/fusionnés (*ATT-Fused*) avec leur niveau de batterie et dernier contact.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_dual_protocol.png"><img src="../img/02_dual_protocol.png" width="240" alt="Liste double protocole et suivi batterie" /></a>
  <br/><sub><em>Capteurs BLE et ANT+, ATT-Fused, radar et niveau de batterie</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 Radar arrière vélo et feu intelligent (BLE V1/V2 et ANT+)

À partir de la version 5.0.0, **aTrainingTracker** offre une prise en charge complète des radars arrière de vélo et feux intelligents (ex. Garmin Varia, Magene, Bryton, Wahoo) :

- **Connectivité double protocole** : Connecte les radars en **Bluetooth LE** (télémétrie V1 et 2D **V2** avec gabarit du véhicule et écart latéral de dépassement, avec invite d'appairage Bluetooth directe si un radar V2 fonctionne en mode V1) ainsi qu'en **ANT+** natif (profil Bike Radar `0x28` et feu Bike Light `0x23`).
- **Superposition visuelle radar (`RadarEdgeOverlay`)** :
  - **Bande compacte** : Fine bande latérale à gauche ou à droite avec points colorés selon la menace.
  - **Smart Overlay** : Affiche les véhicules en bordure pour les radars 1D et sur toute la largeur de voie en 2D pour les radars V2 — au choix en **Badge compact** ou **Vue de dessus** avec silhouettes (véhicule léger, voiture, poids lourd), distance et vitesse d'approche.
  - **Affichage voie libre** : Réglable sur *Bande fine*, *Badge seul* ou *Masquage auto (3s)*.
- **Alertes audio, haptiques et rappel rapide** :
  - Modes d'alerte configurables (*Toutes*, *Approche*, *Rapides seuls ≥ 30 km/h*, *Muet*), **Spatialisation audio stéréo 3D** optionnelle au casque (circulation à droite/gauche, clic discret de changement de voie, hauteur sonore adaptative), amplification haut-parleur et vibration.
  - **Rappel d'alerte audio** : Coupez temporairement le son depuis le menu rapide pour *15 min*, *30 min*, *Menaces élevées uniquement* ou *Silencieux pour le reste du trajet*. La **Synchronisation audio mode peloton** et le **Filtre intelligent d'embouteillage urbain** filtrent les alertes répétitives en groupe ou en ville.
- **Commande du feu arrière et feu stop** :
  - Ouvrez **Feu arrière radar** pour basculer entre *Manuel*, *Mode fixe* (allumage/extinction automatiques avec la séance) et *Automatique* (adapté à la luminosité, aux tunnels, au crépuscule et au trafic), ainsi que les modes *Éteint (Radar uniquement)*, *Continu*, *Peloton*, *Flash de jour* et *Flash de nuit*.
  - **Mode StVZO** : Masque automatiquement les modes clignotants sur les feux conformes StVZO.
  - **Feu stop de décélération** : Intensifie le feu arrière pendant 2,0 s lors d'un freinage marqué détecté par l'IMU/GPS du téléphone (désactivé automatiquement sur les radars dotés d'un capteur de freinage matériel comme le RearVue 820).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_radar_light_sheet.png"><img src="../img/02_radar_light_sheet.png" width="240" alt="Smart Overlay radar et commande du feu arrière" /></a>
  <br/><sub><em>Smart Overlay 2D radar avec panneau feu arrière et mise en sourdine</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Écosystème Polar H10 et Verity Sense

Pour **Polar H10** (ceinture ECG) et **Polar Verity Sense** (brassard optique/natation), **aTrainingTracker** propose une intégration native avancée (Android 13+ pour mémoire hors ligne et IMU en direct) :

- **Mémoire flash hors ligne et rattrapage automatique** : Activez **Enregistrement de sauvegarde** dans les réglages du capteur pour enregistrer dans la mémoire interne (FC + intervalles RR sur Polar H10 ; FC optique 1 Hz sur Polar Verity Sense). Après une coupure BLE ou une séance de natation sans téléphone au bord du bassin, l'application complète automatiquement les plages manquantes à l'arrêt — si la synchro immédiate échoue, une bannière (**Synchroniser maintenant**) permet de récupérer les données ensuite.
- **Dynamique de course et cadence IMU 200 Hz en direct** : Sur une connexion Polar unique, le **Polar H10** diffuse les données d'accéléromètre thoracique à **200 Hz** pour estimer la cadence de course et les métriques de **Dynamique de course** (*Oscillation verticale*, *Temps de contact au sol*, *Équilibre temps contact G/D*, *Longueur de foulée* et *Rapport vertical*) sans podomètre dédié. Le **Polar Verity Sense** fournit la cadence en direct via IMU (ACC/GYRO) en mode capteur bleu.
- **Mode natation Polar Verity Sense** : Enregistrez vos longueurs en mode natation sur le Verity Sense. Après la séance, appuyez sur le bouton du capteur pour revenir à la LED bleue et synchronisez la fréquence cardiaque et les horodatages de virage directement dans votre séance (voir aussi le chapitre 8.2).

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 Odométrie 3D ATT-Fused et EKF barométrique

Le capteur virtuel 3D **ATT-Fused** réunit l'odométrie horizontale et la fusion verticale d'altitude/pente au sein d'une source unique modulable :

- **Fusion position et vitesse (EKF à 5 états)** : Fusionne **positions GNSS**, **capteurs de roue** appairés (avec **auto-étalonnage continu de la roue** sur le GNSS) et le **gyroscope 3D** de votre smartphone pour assurer une trace continue sous tunnels, en milieu urbain dense et en forêt.
- **Fusion altitude et pente (Filtre de Kalman vertical)** : Combine **Altitude barométrique**, **Altitude topographique (DEM)** (cache local de parcours et Open-Meteo), **Altitude GPS** pour corriger la dérive long terme et **couplage vitesse** (verrouillage à l'arrêt et $\mathrm{d}h = g \cdot \mathrm{d}s$), supprimant le dénivelé fantôme à l'arrêt tout en gardant une pente réactive.
- **Contrôle fin** : Touchez **ATT-Fused** dans **Tous les capteurs** pour activer ou désactiver séparément les blocs *Position et vitesse* et *Altitude et pente* ou chaque source d'entrée.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_att_fused_config.png"><img src="../img/02_att_fused_config.png" width="240" alt="Configuration 3D ATT-Fused" /></a>
  <br/><sub><em>Réglages d'ATT-Fused (Position, vitesse, altitude et pente)</em></sub>
</td>
</tr>
</table>

---

[Chapitre précédent : Démarrage rapide](01-quick-start.md) | [Chapitre suivant : Équipement et matrice de capteurs](03-equipment-sensor-matrix.md) | [Retour au sommaire](index.md)
