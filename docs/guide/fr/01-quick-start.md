# Chapitre 1 : Démarrage rapide et première séance

[Deutsch](../de/01-quick-start.md) | [English](../en/01-quick-start.md) | [Español](../es/01-quick-start.md) | [Français](../fr/01-quick-start.md) | [Italiano](../it/01-quick-start.md) | [日本語](../ja/01-quick-start.md) | [Nederlands](../nl/01-quick-start.md) | [Polski](../pl/01-quick-start.md) | [Português](../pt/01-quick-start.md)

<a id="quick-start-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.1 L'onglet Démarrer et la sélection du sport

Lorsque vous ouvrez **aTrainingTracker**, vous arrivez directement sur l'onglet **Démarrer** — prêt à partir immédiatement avec votre seul smartphone ou à connecter vos capteurs, du footing détente jusqu'au marathon ou à l'Ironman :

- **Barre d'état des capteurs (tout en haut)** : Indique d'un coup d'œil les sources internes et externes actives (temps écoulé, signal GPS, altitude, stockage, puis vitesse, cadence, fréquence cardiaque et puissance dès connexion).
- **Lieux favoris** : Si vous lancez une séance depuis un point de référence enregistré (ex. *« Maison détecté »*), l'application étalonne automatiquement l'altimètre barométrique sur l'altitude exacte mémorisée.
- **Recherche de capteurs (`Rechercher`)** : Dès que des capteurs ANT+ ou Bluetooth LE sont appairés, l'application les recherche automatiquement au lancement. Appuyez sur **Rechercher** à tout moment pour relancer un balayage.
- **Démarrer l'entraînement** : Touchez le grand bouton bleu **Play** pour lancer l'enregistrement.
  - *Autorisations :* Lors du premier lancement, l'application demande progressivement les accès nécessaires : **Position** (pour le GPS), **Notifications** (pour l'état en cours), **Appareils à proximité / Bluetooth** (si des capteurs BLE sont associés), **Localisation en arrière-plan (« Toujours autoriser »)** ainsi que l'exclusion de l'**Optimisation de la batterie** afin qu'Android n'interrompe pas les longues sorties écran éteint.
- **Sports (`Course`, `Vélo`, `Autre`)** : Tant que seuls le GPS ou une ceinture cardio sont actifs, le sport reste sur *Autre*. Dès qu'un capteur vélo (vitesse, cadence ou puissance) se connecte, l'application bascule automatiquement sur **Vélo** ; avec un capteur de course, sur **Course**. Vous pouvez aussi sélectionner le sport manuellement à tout moment.
- **Sélectionner un itinéraire (en bas)** : Chargez en option un tracé GPX depuis vos fichiers ou votre historique pour profiter de la carte et du profil d'altitude.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_control_tracking.png"><img src="../img/01_control_tracking.png" width="240" alt="Onglet Démarrer et sélection du sport" /></a>
  <br/><sub><em>L'onglet Démarrer avant le début de l'enregistrement</em></sub>
</td>
</tr>
</table>

---

<a id="live-cockpit-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.2 Le cockpit en direct et le démarrage rapide

Balayez vers la gauche (ou touchez **Standard**, **Puissance**, **Carte** ou **Tours** dans la barre supérieure) pour accéder aux écrans de télémétrie en direct :

- **Tuiles claires avec mini-courbes** : Affiche durée active, distance, heure, vitesse, cadence, fréquence cardiaque et puissance, avec courbes d'évolution sur 5 minutes (*sparklines*) et jauges visuelles de zone colorées.
- **Démarrage direct depuis le cockpit** : Si vous ouvrez le cockpit avant de lancer l'enregistrement, un bandeau compact **Non démarré** avec bouton **Démarrer** permet de lancer la séance sans revenir sur l'onglet *Démarrer*.
- **Radar, feu arrière et sonnette** : Un bandeau latéral optionnel signale les véhicules en approche. En bas restent toujours accessibles le **bouton rapide du feu arrière radar** (avec un radar compatible connecté) et le bouton orange de la **sonnette** (appui bref pour un tintement, appui prolongé pour sonner en continu).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_cockpit_standard.png"><img src="../img/01_cockpit_standard.png" width="240" alt="Cockpit standard en direct" /></a>
  <br/><sub><em>Cockpit actif avec jauges de zones, courbes, radar et sonnette</em></sub>
</td>
</tr>
</table>

---

<a id="starting-and-pausing-workouts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.3 Pause automatique, pause manuelle et arrêt

Pendant votre sortie, **aTrainingTracker** gère automatiquement les arrêts aux feux et les pauses :

- **Pause automatique (`Pause automatique`)** : Dès que vous vous arrêtez et que la vitesse passe sous le seuil réglé, l'application engage **Pause automatique** et fige la durée active. Un bandeau jaune apparaît dans le cockpit ; pour continuer à enregistrer à l'arrêt, touchez **Reprendre maintenant**.
- **Mettre en pause manuellement** : Pour suspendre vous-même l'enregistrement, revenez sur le premier onglet à gauche (nommé **Suivi** pendant la sortie) et appuyez sur la grande icône **Pause**.
- **Reprendre ou arrêter (`Arrêter`)** : Une fois en pause, le premier onglet affiche **Pause** et deux grands boutons côte à côte :
  - **Reprendre (Play)** : Relance l'enregistrement en cours.
  - **Arrêter (Carré)** : Clôture la séance, enregistre immédiatement le fichier dans la base SQLite locale et lance les exportations automatiques configurées.
- **État des capteurs et segments en direct** : Même en pause, l'onglet *Pause* affiche en temps réel vos capteurs connectés et l'altitude étalonnée ; sur la route, les Strava Live Segments s'affichent également automatiquement en bas du cockpit (voir Chapitre 5.3).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_auto_paused.png"><img src="../img/01_auto_paused.png" width="240" alt="Pause automatique et segment en direct" /></a>
  <br/><sub><em>Bandeau Pause automatique et aperçu de segment en direct</em></sub>
</td>
</tr>
</table>

---

[Chapitre suivant : Capteurs et matériel](02-sensors-dual-protocol.md) | [Retour au sommaire](index.md)
