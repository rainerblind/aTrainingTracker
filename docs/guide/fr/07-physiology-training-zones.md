# Chapitre 7 : Physiologie, zones d'entraînement et analyse de performance

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 Modèle Coggan à 7 zones, FTP, CP et W'

Un pilotage scientifique de l'entraînement repose sur des seuils physiologiques justes. Sous **Profil et zones** (dans **Forme et physiologie**), ajustez vos zones de puissance et de fréquence cardiaque :

- **Seuil fonctionnel de puissance (FTP)** : Sert de base aux 7 zones Coggan (de *Z1 Récupération* à *Z4 Seuil* jusqu'à *Z6/Z7 Capacité anaérobie*).
- **Puissance critique (CP) et capacité de travail anaérobie (W')** :
  - `CP` : Puissance aérobie soutenable sur la durée en watts.
  - `W'` : Réserve énergétique anaérobie finie au-dessus de CP en kilojoules (kJ).
  - **Estimateur 2 points CP & W' intégré** : Saisissez deux efforts maximaux pour calculer algébriquement CP et W'.
- **Zones de fréquence cardiaque** : Calcul automatique selon Karvonen à partir de la fréquence cardiaque au repos et maximale.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_training_zones.png"><img src="../img/07_training_zones.png" width="240" alt="Modèle Coggan à 7 zones" /></a>
  <br/><sub><em>Configuration des zones de puissance Coggan dans Profil et zones</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 Métriques scientifiques et histogrammes de zones

Pendant et après l'effort, **aTrainingTracker** calcule des indicateurs physiologiques avancés et des histogrammes haute résolution :

- **Puissance pondérée ($\text{WP}$)** : Puissance pondérée traduisant fidèlement le coût physiologique des variations d'allure (relances, côtes, descentes).
- **Intensité relative ($\text{RI}$)** : Rapport entre WP et votre FTP actuelle ($\text{RI} = \text{WP} / \text{FTP}$).
- **Charge d'entraînement ($\text{Load}$)** : Mesure globale de la contrainte physiologique de la séance :
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Batterie anaérobie Skiba ($W'_{\text{bal}}$)** : Indique en temps réel les kilojoules encore disponibles dans votre réserve anaérobie et sa vitesse de recharge sous CP.
- **Facteur d'efficacité ($\text{EF}$) et découplage aérobie ($\text{Pw:Hr}$)** : Rapport puissance/fréquence cardiaque. Une dérive $\text{Pw:Hr} > 5\%$ signale une fatigue cardiovasculaire.
- **Histogrammes puissance et FC** : Dans l'onglet **Zones**, basculez entre *Barre*, *Colonnes* et *Histogramme* détaillé pour examiner la distribution exacte du temps passé dans chaque tranche.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_power_distribution.png"><img src="../img/07_power_distribution.png" width="240" alt="Distribution de puissance et fréquence cardiaque" /></a>
  <br/><sub><em>Histogrammes des zones cardiaques et de puissance dans l'onglet Zones</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 Charge d'entraînement et forme

Le suivi **Charge d'entraînement et forme** modélise votre progression à long terme selon le modèle impulsion-réponse de Banister :

- **Condition (42j)** : Charge d'entraînement lissée exponentiellement sur les 42 derniers jours (courbe bleue).
- **Fatigue (7j)** : Fatigue aiguë accumulée sur les 7 derniers jours (courbe rose).
- **Forme (équilibre)** : Différence entre condition et fatigue ($\text{Form} = \text{Fitness} - \text{Fatigue}$, courbe orange). Une valeur positive indique une fraîcheur idéale pour la compétition.
- **Ratio ACWR** et **taux de progression sur 7 jours** : Prévenez le surentraînement et planifiez votre affûtage avant vos objectifs.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_telemetry_charts.png"><img src="../img/07_telemetry_charts.png" width="240" alt="Charge d'entraînement et forme" /></a>
  <br/><sub><em>Courbes d'évolution (Condition, Fatigue, Forme)</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 VRC (HRV), DFA α1 en direct et récupération matinale

Depuis la version 5.0.0, **aTrainingTracker** propose une suite complète de variabilité de la fréquence cardiaque pour le guidage du seuil aérobie et le suivi quotidien de la récupération :

- **Flux d'intervalles RR battement par battement** : Utilisez une ceinture ECG sans lissage interne (ex. *Polar H10*, *Polar H9*, *Garmin HRM-Dual / Pro / Pro Plus*). Les capteurs appliquant un lissage logiciel interne sont détectés et signalés automatiquement.
- **Tuiles en direct (`DFA α1`, `rMSSD`, `SDNN`, `Art. %`)** :
  - **DFA α1** est calculé sur une fenêtre glissante de 2 minutes (actualisée toutes les 5 s) et **rMSSD** sur 60 secondes.
  - La **jauge à 3 zones** indique votre charge autonome d'un regard : **Base Aérobie > 0,75** (vert, Zone 2), **Transition de Seuil 0,50–0,75** (orange, Zone 3) et **Haute Intensité / Anaérobie < 0,50** (rouge, Zone 4).
  - Un filtre d'artefacts réglable (par défaut `5,0 %`, ajustable `3,0 %–5,0 %`) écarte automatiquement les fenêtres bruitées.
- **Onglet VFC (DFA α1) et test de seuil guidé** :
  - Dans **Profil et zones → VFC (DFA α1)**, personnalisez vos seuils `T1` (`0,75`) et `T2` (`0,50`) ainsi que l'affichage des jauges.
  - Lancez via **Démarrer le test de seuil guidé** un **Test par paliers progressifs** (paliers de 3 ou 4 minutes) ou un **Test sur rampe continue** (ajusté MRT) pour le vélo (watts) ou la course (allure). Dès que DFA α1 reste sous `0,45` pendant 60 s, `HRVT1` et `HRVT2` sont déterminés sans effort maximal.
- **Bilan matinal VRC et Health Connect** :
  - Effectuez une mesure au repos de 60 s ou 120 s au réveil (ceinture ECG ou PPI optique *Polar Verity Sense* dans une ligne de base optique dédiée, avec prolongation automatique en cas d'artefacts de mouvement), associée en option à **Sommeil et bien-être matinal** (durée de sommeil, qualité, énergie, ressenti musculaire, étiquettes).
  - Dans **Tendance de récupération VRC**, comparez votre moyenne mobile 7 jours à votre corridor SWC sur 60 jours. En option, l'application importe localement la VRC nocturne, la FC de repos et le sommeil depuis **Android Health Connect**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_hrv_dfa_a1.png"><img src="../img/07_hrv_dfa_a1.png" width="240" alt="Zones VFC (DFA α1) et test de seuil" /></a>
  <br/><sub><em>Onglet VFC (DFA α1) dans Profil et zones avec jauge 3 zones et test guidé</em></sub>
</td>
</tr>
</table>

---

[Chapitre précédent : Parcours favoris](06-automatic-route-clustering.md) | [Chapitre suivant : Analyse post-séance et Périodes](08-workout-aftermath-periods.md) | [Retour au sommaire](index.md)
