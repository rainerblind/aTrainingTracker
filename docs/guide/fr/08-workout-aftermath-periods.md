# Chapitre 8 : Analyse post-séance, Périodes 2.0 et statistiques annuelles

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 Analyse détaillée post-séance, actions d'en-tête et trafic radar

Une fois l'entraînement terminé et sauvegardé, l'analyse détaillée s'ouvre avec des onglets configurables (**Aperçu**, **Carte et graphiques**, **Zones**, ainsi que *Courbe de puissance* et *Pauses* selon les données) :

- **Icônes d'action unifiées en en-tête** : En haut à droite, un séparateur fin distingue le réglage global d'affichage (**`[Tune]`** – *Affichage et onglets (toutes les séances)*) des actions propres à la séance (**`[⇄]`** *Changer de parcours favori*, **`[Edit]`** *Modifier cette séance*, **`[Share]`** *Partager cette séance*).
- **Aperçu et métriques clés** : Durée active/totale, distance, dénivelé, WP/RI/Load/VI, EF et Pw:Hr, réserve W', équipement et notes en un coup d'œil.
- **Résumé du trafic radar (`RadarTrafficSummaryCard`)** : Pour les sorties avec radar arrière, une carte dédiée récapitule le nombre de véhicules dépassés, la densité (*véh/km* et *véh/h*), les vitesses max et d'approche, les dépassements à haut risque ainsi que (avec radar V2) l'écartement minimal, les dépassements serrés et la part de poids lourds, avec marqueurs sur la carte.
- **Lissage ERTS post-entraînement** : Activé sous *Paramètres d'expert → Capteurs et GPS*, un lissage bidirectionnel **Extended Rauch-Tung-Striebel (ERTS)** affine automatiquement la trace GPS et le profil altimétrique après l'enregistrement sans déphasage.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_workout_detail.png"><img src="../img/08_workout_detail.png" width="240" alt="Aperçu de séance avec actions d'en-tête et résumé radar" /></a>
  <br/><sub><em>Onglet Aperçu avec actions d'en-tête, métriques et Résumé du trafic radar</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 Analyse DFA α1 et bilan natation

Pour les séances enregistrées avec ceinture cardio VRC ou en natation, **aTrainingTracker** affiche des cartes diagnostiques dédiées :

- **Courbe DFA α1 à 3 zones (axe Y inversé)** : Dans la pile de graphiques, **DFA α1** est tracé sur `[0,2 – 1,4]` avec bandes colorées (vert/orange/rouge) et **axe Y inversé** : une contrainte plus élevée (α1 plus bas) monte donc visuellement comme le pouls et la puissance.
- **Nuage de points DFA α1 et estimation des seuils** : La carte **Dynamique des seuils aérobies DFA α1** croise α1 avec la FC, la puissance ou l'allure avec régression linéaire et repères `T1`/`T2`, complétée par les estimations **HRVT1 / HRVT2** et la **Durabilité autonomique** (dérive de DFA α1 entre début et fin de séance).
- **Bilan natation (`SwimmingSection` et `SwimWorkoutAdjustCard`)** :
  - Activez le sport *Natation* et votre longueur de bassin par défaut (`25 m`, `50 m`, `25 yd` ou *Personnalisé*) sous *Paramètres d'expert → Natation & Bassin*.
  - Après une séance en bassin (ex. synchronisée depuis *Polar Verity Sense*), ajustez directement la longueur du bassin ou le nombre de longueurs via **`+`/`-`** dans la carte **Paramètres de natation** des détails de séance : distance totale et allure se recalculent instantanément.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_hrv_dfa_aftermath.png"><img src="../img/08_hrv_dfa_aftermath.png" width="240" alt="Graphique DFA α1 à axe inversé et nuage de points" /></a>
  <br/><sub><em>Série temporelle DFA α1 à 3 zones (axe Y inversé) et nuage de points des seuils</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 Périodes 2.0 : vues semaines, mois et années

Pour suivre vos cycles d'entraînement et volumes saisonniers dans le temps :

- **Agrégation calendaire** : Naviguez fluidement entre les onglets *Jours*, *Semaines*, *Mois* et *Années* dans **Périodes**.
- **Cartes hebdomadaires et mensuelles** :
  - Affichent les totaux de durée, distance et dénivelé avec barres quotidiennes.
  - La plus longue séance de la période est mise en avant avec aperçu cartographique et statistiques clés.
- **Filtre par sport** : Filtrez par vélo, course ou autres sports pour analyser chaque discipline séparément.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_periods_screen.png"><img src="../img/08_periods_screen.png" width="240" alt="Vue hebdomadaire Périodes 2.0" /></a>
  <br/><sub><em>Vue hebdomadaire avec diagramme en barres et carte de parcours</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 Grille d'activité annuelle (*Activité annuelle*)

Dans la vue annuelle, la grille **Activité annuelle** représente chaque jour de l'année calendaire en un coup d'œil :

- **Code couleur par sport** :
  - Chaque case prend la couleur de votre activité principale du jour : **Bleu** pour le vélo, **Orange** pour la course et **Turquoise** pour les autres sports.
- **4 niveaux d'intensité par quartiles** :
  - La saturation reflète la charge du jour (du pastel léger à la teinte soutenue).
- **Motivation continue** : Met en valeur votre régularité et rend immédiatement lisibles périodes d'affûtage et phases de récupération.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_yearly_activity_grid.png"><img src="../img/08_yearly_activity_grid.png" width="240" alt="Grille d'activité annuelle" /></a>
  <br/><sub><em>Grille annuelle avec code couleur par sport sur 4 niveaux</em></sub>
</td>
</tr>
</table>

---

[Chapitre précédent : Physiologie et zones](07-physiology-training-zones.md) | [Chapitre suivant : Souveraineté des données et export](09-export-cloud-sync.md) | [Retour au sommaire](index.md)
