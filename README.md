# XSMP

Plugin **Paper 26.3** pour un SMP vanilla entre potes : horaires d'ouverture gérés en jeu, whitelist maison, rappels avant fermeture, redémarrages propres, mises à jour automatiques depuis GitHub, rangs avec badges, chat avec emojis, et quelques commandes pratiques.

![Badges et emojis](design/apercu-rangs.png)

## Fonctionnalités

### Rangs et badges
Un badge s'affiche à gauche du pseudo : **au-dessus de la tête**, dans la **tab list** et dans le **chat**. Les images viennent d'un **pack de ressources** imposé par le plugin.

| Rang | Couleur | Attribution |
|---|---|---|
| **Majorant** | rouge | groupe LuckPerms `majorant` (permission `xsmp.rank.majorant`, toutes les permissions) |
| **Maire** | jaune | groupe LuckPerms `maire` (permission `xsmp.rank.maire`, tu ajoutes ses permissions toi-même) |
| **Préparationnaire** | gris | tous les autres joueurs (groupe `default`) |
| **Minorant** | violet | **automatique** : le joueur qui a le **plus de morts**. Le badge remplace son rang jusqu'à ce que quelqu'un le dépasse, puis il retrouve son rang. |

- Le compteur de morts démarre avec les statistiques Minecraft déjà existantes. Dans le GUI (`/xsmp` → *Morts & Minorant*), tu peux le modifier pour chaque joueur (+1, -1, valeur exacte) ou tout remettre à zéro.
- La tab list est triée par rang, et le tag `[AFK]` s'affiche après le pseudo.

### Pack de ressources
- Le plugin **héberge lui-même** le pack sur un 2ᵉ port (`resource-pack.port`, **25566** par défaut). Le lien utilise l'adresse que le joueur a tapée pour se connecter.
- Le pack est **obligatoire** : un joueur qui le refuse est déconnecté avec un message qui explique comment l'activer (les admins ne sont jamais déconnectés).
- Si le téléchargement échoue (port fermé…), le joueur est prévenu sans être déconnecté. Tu peux changer ce comportement avec `resource-pack.kick-on-failure`. `/xsmp pack` affiche l'état du pack et te le renvoie.

### Chat
- Format : `[badge] Pseudo » message`, avec le pseudo à la couleur du rang. Au survol : le rang. Au clic : message privé.
- **Emojis** : `:sob:`, `:joy:`, `:fire:`, `:heart:`, `:skull:`… (12 emojis, alias français comme `:mdr:` ou `:pleure:`). Ils s'autocomplètent avec Tab, et `/emojis` les liste.
- Messages de connexion et de déconnexion avec le badge.
- `/annonce <message>` (ops) : grand message encadré, titre à l'écran et son. Le message accepte MiniMessage et les emojis.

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
Chaque commande marche en raccourci (`/coords`) **et** via `/xsmp` (`/xsmp coords`). Les doublons `/xsmp:…` sont masqués de l'autocomplétion. Chaque commande peut être **désactivée** dans le GUI (`/xsmp` → *Commandes*). Elle ne marche alors plus pour personne et disparaît de l'autocomplétion.

| Commande | Description |
|---|---|
| `/coords [joueur]` | Partage ta position dans le chat (ou en privé). Clic pour copier, conversion Nether ↔ Overworld au survol. |
| `/playtime [joueur\|top]` | Temps de jeu (statistique vanilla) et classement. |
| `/seen <joueur>` | Dernière connexion d'un joueur. |
| `/afk` | Passe en AFK. Il y a aussi une détection automatique après 5 min : tag `[AFK]` dans la tab list, et les joueurs AFK **ne bloquent pas la nuit**. |
| `/mort [top]` | Coordonnées de ta dernière mort, distance et direction (tu les reçois aussi en privé à chaque mort). `/mort top` : classement des morts. |
| `/emojis` | Liste des emojis, clic pour les insérer. |
| `/annonce <message>` | Annonce à tout le serveur (permission `xsmp.announce`, ops par défaut). |

`/xsmp` sans argument affiche aux joueurs la liste de leurs commandes.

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
| `/xsmp rangs setup` | Crée les groupes LuckPerms `majorant` et `maire` (à faire une fois) |
| `/xsmp rangs` | Liste les rangs et les joueurs connectés |
| `/xsmp rang <joueur> <majorant\|maire\|prepa>` | Donne un rang (via LuckPerms) |
| `/xsmp morts` | GUI des compteurs de morts / Minorant |
| `/xsmp morts set <joueur> <nombre>` | Change le nombre de morts d'un joueur |
| `/xsmp morts reset [joueur]` | Remet à zéro un joueur ou tout le monde |
| `/xsmp commandes` | GUI pour activer / désactiver les commandes joueurs |
| `/xsmp pack` | État du pack de ressources (et te le renvoie) |

**Permissions :** `xsmp.admin` (op), `xsmp.announce` (op), `xsmp.bypass` (accès serveur fermé, à donner via LuckPerms), `xsmp.rank.majorant` / `xsmp.rank.maire` (données par les groupes LuckPerms), `xsmp.chat.emoji`, `xsmp.coords`, `xsmp.playtime`, `xsmp.seen`, `xsmp.afk`, `xsmp.death`, `xsmp.emojis` (tout le monde).

## Installation

1. Télécharge `XSMP.jar` depuis la dernière [release](https://github.com/Slipers/XSMP/releases) et mets-le dans `plugins/`.
2. Démarre le serveur une fois, puis ouvre `plugins/XSMP/config.yml`.
3. **Token GitHub** (obligatoire pour l'auto-update car le repo est privé) :
   - va sur <https://github.com/settings/personal-access-tokens/new> ;
   - *Repository access* : **Only select repositories** → `Slipers/XSMP` ;
   - *Permissions* → *Contents* : **Read-only** (rien d'autre) ;
   - colle le token dans `updater.token`, puis tape `/xsmp reload`.
4. Sur ton panel, active le **redémarrage automatique** quand le serveur s'arrête, pour que `/xsmp restart` relance bien le serveur. Si tu lances le serveur avec un script en boucle, mets plutôt `restart.method: SCRIPT`.
5. **Port du pack de ressources** : sur ton panel, ajoute une allocation / un port pour **25566** (ou change `resource-pack.port` pour un port que ton hébergeur t'a donné). Sans ça, les joueurs ne peuvent pas télécharger le pack et les badges s'affichent mal.
6. **Rangs** : installe [LuckPerms](https://luckperms.net), puis tape `/xsmp rangs setup` une fois et `/xsmp rang <pseudo> majorant` (ou `maire`).
7. En jeu : `/xsmp` pour régler les horaires, la whitelist, les rappels, les commandes et les morts.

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

Les textures du pack (badges, emojis) et l'aperçu `design/apercu-rangs.png` sont générés par un script :

```powershell
java -Dfile.encoding=UTF-8 tools/design/BadgeDesigner.java .
```
