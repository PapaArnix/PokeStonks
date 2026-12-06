<p align="center">
  <img src="PokeStonks-logo.png" alt="PokéStonks Logo" width="220" />
</p>

# PokéStonks

Mod client **Fabric 1.21.1** conçu pour **PokeIsland** : suivi passif des prix GTS, carte interactive avec radar, HUDs personnalisables et interface de combat unifiée.

---

## 📸 Aperçu en jeu

### HUDs en jeu (Minimap, Équipe, Argent, Timer Légendaire, Pokédex, Missions, Pass)
![HUDs en jeu](docs/images/hud-ingame.png)

### Éditeur de HUD & Personnalisation (`O` ou `/pokestonks`)
![Éditeur de HUD PokéStonks](docs/images/hud-editor.png)

### Tendance des prix GTS sur 30 jours
![Graphique GTS 30 jours](docs/images/gts-chart.png)

---

## ✨ Fonctionnalités principales

### 💰 GTS & Économie
- **Historique des prix (30 jours)** : enregistrement passif des prix unitaires lors de la navigation dans le GTS.
- **Graphique intégré & Infobulles** : affichage de la moyenne, du minimum et du maximum sur 30 jours directement dans le lore des items et dans un panneau graphique latéral.
- **HUD Argent** : affichage permanent du solde sur le serveur.

### 🗺️ Carte, Minimap & Radar
- **Minimap & Carte plein écran** : rendu des chunks, mode grotte automatique, grille des chunks et courbes de niveau.
- **Radar d'entités & Alertes** : repérage des Pokémon (**Shiny**, **Légendaires**, **PokeHunt**, non-capturés du Pokédex, **Living Dex manquant en vert** et **Wishlist** personnalisable) avec alertes visuelles et sonores, ainsi que joueurs, mobs et **cristaux de raid**.
- **Alerte Cristaux de Raid** : notification HUD dédiée avec direction, distance en temps réel, Tier (`T1`–`T7`), Pokémon Boss, type élémentaire, statut et nombre de joueurs.
- **Waypoints & Balises 3D** : création de repères manuels, waypoint automatique au lieu de mort et balises visibles en jeu.

### 🖥️ HUDs, Thèmes & Éditeur intégré
- **5 Thèmes visuels globaux** : *GTS Classique*, *Néon Sombre*, *Émeraude*, *Pokéball Crimson* et *Royaume Doré*, changeables en temps réel depuis l'éditeur.
- **HUDs en jeu** : Timer Légendaire, Grand Timer, Légendaires, Missions, Quêtes du Pass, Alertes de quête, XP Dresseur, Pokédex, PokeHunt, Équipement, FPS/CPS, Éclosion d'œufs et Alerte d'évolution.
- **Sélecteur d'équipe** : affichage de votre équipe Pokémon déplaçable avec orientation **verticale ou horizontale**.
- **Éditeur de HUD** : déplacez, redimensionnez (échelle) et activez/désactivez chaque élément librement, avec un bouton pour basculer entre le **mode normal** et le **mode combat**.
- **Profils de HUD & Partage** : sauvegardez plusieurs configurations de HUD, renommez-les, changez de profil en 1 clic, et **exportez / importez** vos configurations via un code partageable (`POKESTONKS-HUD:...`).

### ⚔️ Combat & PC
- **HUDs de combat unifiés** : fiches Pokémon allié et ennemi (PV, stats complètes / stats de base, talent, nature, objet tenu, estimation de vitesse, boosts), journal de combat et menu/HUD des attaques déplaçable, avec masquage automatique des HUDs hors combat.
- **Tri & Recherche PC** : panneau intégré au PC Cobblemon pour trier par Pokédex #, Nom, Niveau, Shiny, Légendaires, IVs % ou Type (boîte actuelle ou tout le PC), avec **barre de recherche** (nom, type, `shiny`, `leg`, `6iv`) et accès direct à la boîte.
- **Messagerie Privée (`/pokemsg` ou `M`)** : HUD aperçu des MP + fenêtre de messagerie complète par conversations (bulles de discussion, joueurs en ligne, réponse directe sans retaper `/msg`).
- **Navigation & Recherche Coffres Privés (`/pv`)** : interface déplaçable et thématisée pour les coffres `1` à `5` (renommage `✎`, recherche multi-coffres via cache local, filtres rapides, grande liste triable par Qté/Nom/Rareté/Valeur GTS, et estimation de la valeur GTS du coffre).

---

## 🎮 Raccourcis & Commandes

| Touche par défaut | Action |
| :--- | :--- |
| `O` | Ouvrir l'éditeur de HUD |
| `J` | Ouvrir la carte plein écran |
| `B` | Créer un waypoint |
| `]` / `[` | Zoomer / dézoomer la minimap |

**Commandes client :**
- `/pokestonks` ou `/pokehud` — Ouvre l'éditeur de HUD
- `/pokemap` ou `/carte` — Ouvre la carte plein écran
- `/pokewaypoint` — Ouvre la gestion des waypoints
- `/pokewishlist` — Gère la liste de souhaits du radar

---

## 📦 Prérequis & Compilation

- **Minecraft** : `1.21.1`
- **Fabric Loader** : `>= 0.16.0`
- **Fabric API** : `0.104.0+1.21.1`
- **Java** : `21`

Pour compiler le mod depuis les sources :
```bash
./gradlew build
```
Le fichier `.jar` compilé est généré dans `build/libs/`.

---

## 📄 Licence

Ce projet est sous licence [MIT](LICENSE).
