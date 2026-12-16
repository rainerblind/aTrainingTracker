# Chapitre 6 : Parcours favoris et regroupement automatique

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 Moteur de reconnaissance automatique des circuits

La plupart des sportifs répètent des boucles fétiches, trajets domicile-travail ou parcours d'entraînement réguliers. **aTrainingTracker** identifie ces itinéraires de façon entièrement autonome :

- **Regroupement spatial autonome** : À l'issue de chaque séance, un algorithme de correspondance spatiale compare votre trace GPS à votre base historique.
- **Parcours favoris avec cartes 175×120 dp** : Les tracés similaires répétés sont automatiquement réunis sous **Parcours favoris** avec des **aperçus cartographiques élargis de 175×120 dp**, le meilleur temps, la distance et le nombre de répétitions.
- **Nommage automatique et numérotation séquentielle** :
  - Nommez un parcours favori une seule fois (ex. *« bike2work Vaihingen »* ou *« Schönbuch-Hausrunde »*) : toutes vos futures sorties sur cette boucle reprendront ce titre automatiquement.
  - Des compteurs consécutifs (ex. *« bike2work Vaihingen #46 »*) et jalons célèbrent votre régularité.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_expanded.png"><img src="../img/06_cluster_expanded.png" width="240" alt="Vue d'ensemble des Parcours favoris" /></a>
  <br/><sub><em>Parcours favoris avec aperçus 175×120 dp et meilleurs chronos</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 Détail du cluster et évolution des performances

Touchez n'importe quel parcours favori pour ouvrir son analyse historique complète :

- **Évolution des performances (Durée vs Allure)** : Comparez vos temps et vitesses sur l'ensemble des passages passés de cette boucle.
- **Détection automatique des valeurs aberrantes** : Les sorties atypiques (arrêts en ville, courses ou crevaison) sont marquées automatiquement comme **Valeur aberrante** afin de ne pas fausser vos moyennes.
- **Statistiques cumulées et superposition des traces** : Consultez meilleur temps, moyenne, distance totale et dénivelé cumulé avec toutes vos traces superposées sur la carte.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_heatmap.png"><img src="../img/06_cluster_heatmap.png" width="240" alt="Détail du cluster et carte thermique" /></a>
  <br/><sub><em>Courbe de progression avec valeurs aberrantes et superposition de traces</em></sub>
</td>
</tr>
</table>

---

[Chapitre précédent : Cartes, itinéraires et segments](05-maps-routes-climbs-segments.md) | [Chapitre suivant : Physiologie et zones](07-physiology-training-zones.md) | [Retour au sommaire](index.md)
