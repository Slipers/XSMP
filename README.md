# XSMP

Plugin **Paper 26.3** pour un SMP vanilla entre potes : horaires d'ouverture gérés en jeu, whitelist maison, rappels avant fermeture, redémarrages propres, mises à jour automatiques depuis GitHub, et quelques commandes pratiques.

## Fonctionnalités

### Horaires d'ouverture + whitelist
- **Créneaux d'ouverture** définis dans un GUI (`/xsmp`) : jour, heure et minute d'ouverture et de fermeture. Un créneau peut couvrir plusieurs jours (ex : *vendredi 12:00 → lundi 00:00*).
- En dehors des créneaux, le serveur est **fermé** : seuls les joueurs de la **whitelist XSMP** (et les ops) peuvent se connecter. Cette whitelist est propre au plugin, la whitelist vanilla n'est pas utilisée.
- **Trois modes** : *Planning automatique*, *Toujours ouvert*, *Fermé (whitelist)*.
- Aperçu de la semaine jour par jour dans le GUI.
- **MOTD** dans la liste des serveurs : `● Ouvert jusqu'à lundi à 00:00` / `● Fermé · réouverture vendredi à 12:00`.

### Rappels et fermeture
- Rappels dans le chat (avec un son) avant la fermeture, par défaut **1 h, 30 min, 15 min, 5 min, 1 min et 30 s**. Tu peux les ajouter, les modifier ou les supprimer dans le GUI.
- **Compte à rebours** en gros titre les 5 dernières secondes (durée réglable).
- À la fermeture, les joueurs hors whitelist sont **déconnectés avec un message** qui indique la date de réouverture. Ceux de la whitelist restent connectés.
- Si la fermeture n'était pas prévue (passage en mode *Fermé*, créneau modifié), les joueurs ont 15 s de préavis (réglable).

### Redémarrage et mises à jour
- `/xsmp restart <temps>` : compte à rebours adapté au délai (chat, boss bar, titres), recherche et téléchargement de la dernière version, déconnexion des joueurs avec un message, puis arrêt propre (le panel relance le serveur).
- `/xsmp reload` : recharge la config, cherche une nouvelle version sur GitHub, la télécharge et propose de redémarrer (boutons cliquables).
- **À chaque démarrage**, le plugin vérifie s'il existe une nouvelle version (et la télécharge si tu le veux).

### Commandes pour les joueurs
| Commande | Description |
|---|---|
| `/coords [joueur]` | Partage ta position dans le chat (ou en privé). Clic pour copier, conversion Nether ↔ Overworld au survol. |
| `/playtime [joueur\|top]` | Temps de jeu (statistique vanilla) et classement. |
| `/seen <joueur>` | Dernière connexion d'un joueur. |
| `/afk` | Passe en AFK. Il y a aussi une détection automatique après 5 min : tag `[AFK]` dans la tab list, et les joueurs AFK **ne bloquent pas la nuit**. |
| `/mort` | Coordonnées de ta dernière mort, distance et direction. Tu les reçois aussi en privé à chaque mort. |

## Commandes admin (`xsmp.admin`, ops par défaut)

| Commande | Description |
|---|---|
| `/xsmp` (ou `/xmp`) | Ouvre le panneau d'administration |
| `/xsmp status` | État du serveur, prochaine fermeture/réouverture |
| `/xsmp auto` / `open` / `close` | Change le mode d'accès |
| `/xsmp whitelist add <pseudo...>` | Ajoute un ou plusieurs joueurs |
| `/xsmp whitelist remove <pseudo>` | Retire un joueur |
| `/xsmp whitelist list` | Liste la whitelist |
| `/xsmp restart <temps>` | Redémarre dans `10s`, `5m`, `1h30`… |
| `/xsmp restart cancel` | Annule le redémarrage |
| `/xsmp reload` | Recharge la config et télécharge la dernière version |
| `/xsmp version` | Vérifie la version sans rien télécharger |

**Permissions :** `xsmp.admin` (op), `xsmp.bypass` (accès serveur fermé, à donner via un plugin de permissions), `xsmp.coords`, `xsmp.playtime`, `xsmp.seen`, `xsmp.afk`, `xsmp.death` (tout le monde).

## Installation

1. Télécharge `XSMP.jar` depuis la dernière [release](https://github.com/Slipers/XSMP/releases) et mets-le dans `plugins/`.
2. Démarre le serveur une fois, puis ouvre `plugins/XSMP/config.yml`.
3. **Token GitHub** (obligatoire pour l'auto-update car le repo est privé) :
   - va sur <https://github.com/settings/personal-access-tokens/new> ;
   - *Repository access* : **Only select repositories** → `Slipers/XSMP` ;
   - *Permissions* → *Contents* : **Read-only** (rien d'autre) ;
   - colle le token dans `updater.token`, puis tape `/xsmp reload`.
4. Sur ton panel, active le **redémarrage automatique** quand le serveur s'arrête, pour que `/xsmp restart` relance bien le serveur. Si tu lances le serveur avec un script en boucle, mets plutôt `restart.method: SCRIPT`.
5. En jeu : `/xsmp` pour régler les horaires, la whitelist et les rappels.

Tous les textes (messages, kick, MOTD) se modifient dans `config.yml` au format [MiniMessage](https://docs.papermc.io/adventure/minimessage/format). Les horaires, la whitelist et les rappels sont stockés dans `plugins/XSMP/data.yml`.

## Fonctionnement de l'auto-update

1. Le plugin interroge l'API GitHub (`/releases/latest`) avec ton token.
2. Si la version de la release est plus récente, `XSMP.jar` est téléchargé et vérifié, puis placé dans `plugins/update/`.
3. Au démarrage suivant, Paper remplace automatiquement l'ancien jar par celui-ci.

## Publier une nouvelle version

```powershell
.\scripts\release.ps1 1.0.1
```

Le script compile le plugin, met à jour la version, crée le tag `v1.0.1` et pousse le tout. GitHub Actions publie ensuite `XSMP.jar` dans une release. Sur le serveur, il reste à taper `/xsmp reload`, puis `/xsmp restart 1m`.

## Compiler soi-même

Il faut Java 25 ou plus récent.

```powershell
.\gradlew.bat build
```

Le jar se trouve dans `build/libs/XSMP.jar`.
