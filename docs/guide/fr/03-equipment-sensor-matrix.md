# Chapitre 3 : Équipement et matrice de capteurs

[Deutsch](../de/03-equipment-sensor-matrix.md) | [English](../en/03-equipment-sensor-matrix.md) | [Español](../es/03-equipment-sensor-matrix.md) | [Français](../fr/03-equipment-sensor-matrix.md) | [Italiano](../it/03-equipment-sensor-matrix.md) | [日本語](../ja/03-equipment-sensor-matrix.md) | [Nederlands](../nl/03-equipment-sensor-matrix.md) | [Polski](../pl/03-equipment-sensor-matrix.md) | [Português](../pt/03-equipment-sensor-matrix.md)

<a id="equipment-management"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.1 Gestion des vélos et chaussures de course

Pour les athlètes possédant plusieurs vélos (route, gravel, VTT, contre-la-montre) ou plusieurs paires de chaussures, **aTrainingTracker** centralise le suivi du matériel sous **Équipement** (*Vélos et chaussures*) :

- **Vélos** : Enregistrez chaque vélo avec son nom personnalisé, ses disciplines (ex. *Vélo*, *MTB*, *Time Trial*), son identifiant Strava optionnel et ses capteurs dédiés.
- **Chaussures de course (*Chaussures*)** : Gérez votre rotation de paires selon le modèle et la pratique.
- **Historique complet** : L'application cumule automatiquement distance totale, temps actif, dénivelé positif, nombre de séances ainsi que les dates de première et dernière utilisation.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_bikes.png"><img src="../img/03_equipment_bikes.png" width="240" alt="Gestion des vélos dans le garage" /></a>
  <br/><sub><em>Vue d'ensemble des vélos avec kilométrage et heures cumulées</em></sub>
</td>
</tr>
</table>

---

<a id="sensor-to-gear-matrix"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.2 La matrice capteurs-équipement

Si vous disposez de capteurs de puissance ou de vitesse montés à demeure sur des vélos distincts, inutile de modifier vos réglages avant de partir :

- **Détection automatique** : Liez vos capteurs à un vélo ou à une paire de chaussures (depuis la fiche du capteur ou directement dans la **Matrice de capteurs**). Dès qu'**aTrainingTracker** reçoit un signal de ce capteur, l'équipement correspondant est sélectionné automatiquement.
- **Comptabilisation exacte** : Évite qu'une sortie VTT soit comptabilisée par erreur sur votre vélo de route ou vos chaussures de bitume.
- **Synchronisation Strava** : Lors de l'envoi automatique, l'activité est directement associée au bon matériel sur Strava.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_shoes.png"><img src="../img/03_equipment_shoes.png" width="240" alt="Chaussures et attribution des sports" /></a>
  <br/><sub><em>Gestion des chaussures et association aux disciplines</em></sub>
</td>
</tr>
</table>

---

<a id="wheel-sensors-guidance"></a>

## 3.3 Pourquoi utiliser 1 ou 2 capteurs de roue en plus du GPS ?

Les smartphones modernes intègrent un GPS, mais le signal satellite subit des délais de filtrage, des masquages sous les arbres et des réflexions parasites. L'ajout de capteurs de vitesse physiques sur les roues (ANT+ ou Bluetooth LE) offre des bénéfices décisifs :

- **1 capteur de roue + GPS** :
  - **Vitesse sans latence** : Réponse instantanée lors des relances et sprints sans retard de lissage GPS.
  - **Navigation à l'estime (Dead Reckoning)** : Mesure exacte de la vitesse et de la distance sous feuillage dense, dans les tunnels, les rues encaissées et les lacets alpins.
  - **Pente instantanée précise (%)** : La combinaison vitesse de roue + variation barométrique donne un pourcentage de pente réactif et sans saccades.
- **2 capteurs de roue (avant + arrière) + GPS** :
  - **Surveillance indirecte de pression des pneus (iTPMS)** : Une perte de pression réduit le rayon effectif de roulement et accélère la rotation relative de cette roue. En comparant les tours relatifs avant/arrière sur une fenêtre de 150–250 m, l'application détecte précocement une crevaison lente (en distinguant roue avant et roue arrière).
  - **Étalonnage indépendant des circonférences** : Le GPS étalonne automatiquement les deux roues séparément en conditions réelles de charge.
  - **Fusion odométrique multicapteur** : La redondance garantit une distance continue même en cas de micro-coupure radio ou de pile faible sur un capteur.
- **Pastilles de position dans la matrice** : Dans la Matrice de capteurs, les capteurs de roue affichent une pastille compacte (**Av** pour roue avant, **Ar** pour roue arrière). Touchez la cellule pour réaffecter ou dissocier ; des garde-fous empêchent d'assigner deux fois la même position sur un même vélo.

---

[Chapitre précédent : Capteurs et matériel](02-sensors-dual-protocol.md) | [Chapitre suivant : Cockpit en direct et onglets](04-live-cockpit-tabs.md) | [Retour au sommaire](index.md)
