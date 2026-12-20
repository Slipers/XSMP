# Guide : installer le proxy Velocity et le lobby XSMP

Ce guide installe le réseau **proxy Velocity + lobby + SMP** chez ton hébergeur. Les joueurs se connectent au proxy, arrivent au lobby (menus, duels), puis rejoignent le SMP.

Le **même `XSMP.jar`** va sur les trois serveurs : il voit tout seul s'il tourne sur Velocity ou sur Paper.

> On dit souvent « bungee » pour un proxy Minecraft. Ici, c'est **Velocity**, pas BungeeCord : XSMP ne marche qu'avec Velocity.

---

## 0. Avant de commencer

- **Sauvegarde ton SMP** : `/xsmp` → *Réglages* → sauvegarde manuelle (fichier `.zip` dans le dossier `backups/` du SMP), ou la sauvegarde de ton panel.
- Prends la **dernière version de XSMP** sur les [releases GitHub](https://github.com/Slipers/XSMP/releases). Le proxy, le lobby et le SMP doivent avoir **la même version**.
- Il faut **Java 25** sur les trois serveurs, proxy compris (réglage « image Docker » ou « version Java » sur la plupart des panels).

## 1. Créer les serveurs sur le panel

| Serveur | Logiciel | RAM conseillée | Plugins |
|---|---|---|---|
| Proxy | **Velocity** (dernière version stable) | 1 Go (2 Go c'est large) | `XSMP.jar` |
| Lobby | **Paper 26.4.1** | 4 Go | `XSMP.jar` seulement |
| SMP | ton serveur actuel | comme maintenant | `XSMP.jar` + tes plugins (LiteBans, LuckPerms...) |

Note pour chaque serveur **l'adresse interne et le port** donnés par le panel (par exemple `127.0.0.1:25566`). Si tes serveurs sont sur des machines différentes, utilise l'adresse IP privée que le panel affiche.

Le **port du proxy** est celui que les joueurs utiliseront. C'est souvent le port principal de ton offre ; tu peux donner un autre port au SMP.

### Panel Pterodactyl : l'egg du proxy

L'egg Velocity habituel de Pterodactyl (ptero-eggs) a deux défauts pour XSMP : il ne propose pas Java 25, et il fabrique la clé `forwarding.secret` à partir de l'heure d'installation, ce qui la rend devinable. Utilise plutôt [`pterodactyl/egg-velocity-xsmp.json`](pterodactyl/egg-velocity-xsmp.json) : même egg, mais avec Java 25 et une clé vraiment aléatoire.

1. *Admin* → *Nests* → bouton **Import Egg** : choisis le fichier, et le nest *Minecraft*.
2. Crée le serveur proxy avec l'egg **Velocity (XSMP)**.
3. Ne coche pas **Force Outgoing IP** (dans l'egg) : sinon le proxy ne peut plus joindre le lobby et le SMP sur la même machine.
4. L'egg règle tout seul la ligne `bind` de `velocity.toml` avec le port du serveur.

Si ton proxy a déjà été installé avec l'egg d'origine : arrête-le, supprime `forwarding.secret`, redémarre (Velocity en crée une aléatoire), puis retape la nouvelle ligne `xsmp proxy ...` sur le lobby et le SMP.

## 2. Le lobby

1. Mets `XSMP.jar` dans `plugins/` du lobby. N'ajoute rien d'autre : LiteBans reste sur le SMP, LuckPerms n'est pas obligatoire.
2. Démarre le lobby. La console demande « lobby ou survie ? ». Tape :

   ```
   xsmp mode lobby
   ```

   (Ou connecte-toi en op : une fenêtre te pose la question.) En mode lobby, XSMP coupe la whitelist de Minecraft (`white-list=false`), parce que tout le monde doit pouvoir entrer au lobby.
3. Laisse-le tourner. Au premier démarrage, il crée ses arènes de duel (voir plus bas).

Le SMP, lui, est reconnu tout seul comme « survie » puisqu'il a déjà ses données. Rien à taper pour le mode.

## 3. Le proxy Velocity

1. Mets `XSMP.jar` dans `plugins/` du proxy et démarre-le **une fois**. XSMP passe `player-info-forwarding-mode` en `"modern"` dans `velocity.toml` s'il le faut.
2. Arrête le proxy et ouvre `velocity.toml` :
   - `bind` : l'adresse et le port du proxy, par exemple `bind = "0.0.0.0:25565"`. Sur un panel, mets le port attribué au proxy (certains panels le règlent eux-mêmes).
   - `online-mode = true` : garde-le à `true`. C'est le proxy qui vérifie les comptes Minecraft.
   - Remplace la section `[servers]` par tes deux serveurs, avec leurs adresses internes :

     ```toml
     [servers]
     lobby = "127.0.0.1:25566"
     smp = "127.0.0.1:25567"
     try = ["lobby"]
     ```

     Les noms comptent peu : XSMP apprend tout seul lequel est le lobby. Garde `try = ["lobby"]` : tout le monde arrive au lobby.
   - Vide la section `[forced-hosts]` (laisse juste la ligne `[forced-hosts]`). Les exemples fournis par Velocity pointent vers des serveurs qui n'existent pas, et Velocity refuse de démarrer.
3. Redémarre le proxy. Sa console affiche une ligne qui commence par `xsmp proxy`, suivie d'une **clé secrète**. Copie cette ligne entière.

> La clé est un secret (fichier `forwarding.secret` du proxy) : ne la partage pas et ne la publie nulle part.

## 4. Brancher le lobby et le SMP sur le proxy

1. **Dans la console du lobby**, colle la ligne `xsmp proxy <clé>` copiée sur le proxy, puis redémarre le lobby.
2. **Dans la console du SMP**, colle la même ligne, puis redémarre le SMP.

Cette commande règle tout : Velocity activé avec la clé dans `config/paper-global.yml`, et `online-mode=false` dans `server.properties`. Les comptes restent vérifiés par le proxy. Grâce à la clé, personne ne peut entrer sur le lobby ou le SMP sans passer par le proxy.

## 5. Vérifier

Au démarrage, le proxy liste les serveurs de `velocity.toml`, mais il ne sait pas encore lequel est le lobby et lequel est le SMP : **chaque serveur se présente au proxy à la première connexion d'un joueur passé par le proxy**. Avant la toute première connexion, `0 serveur(s) connu(s)` (2.0.0 et 2.0.1) ou « aucun serveur ne s'est encore présenté » est donc normal.

1. Connecte-toi à l'**adresse du proxy** (son IP et son port). Tu dois arriver au lobby, dans le menu plein écran. Console du proxy : `le serveur « lobby » s'est présenté : c'est le lobby` ; console du lobby : `Réseau : connecté au proxy`.
2. Dans le menu : onglet *Jouer* → **Rejoindre** le SMP. Console du proxy : `... s'est présenté : c'est un serveur de survie (SMP)`, puis `réseau complet` ; console du SMP : `Réseau : connecté au proxy`.
3. `/lobby` pour revenir. Au prochain démarrage du proxy, il se souvient des deux (`déjà reconnus : ...`).

## 6. Donner la nouvelle adresse aux joueurs

- Les joueurs utilisent **l'adresse du proxy**, plus celle du SMP.
- Si tu as un nom de domaine, fais-le pointer vers le proxy : enregistrement A vers l'IP, plus un enregistrement SRV `_minecraft._tcp` si le port n'est pas 25565.
- Si ton panel le permet, ne publie plus les ports du lobby et du SMP. La clé bloque déjà les connexions directes.

---

## Ce qui tourne où

- **Candidatures** : toujours gérées **sur le SMP** (`/xsmp` → *Candidatures & factions*). Le lobby reçoit le formulaire tout seul et l'affiche au bouton **Candidater**.
- **Bannissements (LiteBans)** : seulement sur le SMP. Un joueur banni peut encore aller au lobby.
- **Amis et messages privés** : sur tout le réseau. La liste est gardée par le proxy.
- **Duels** : au lobby. Stats et kits réorganisés dans `plugins/XSMP/duels.yml` du lobby.
- **Mises des duels** : sur le SMP (`plugins/XSMP/enjeux.yml`). La copie des inventaires du SMP pour la tuile **SMP** est gardée par le proxy (`plugins/xsmp/inventaires-smp.json`).

## Duels

- **Arènes** : `duels.arenes` dans `config.yml` **du lobby**. Par défaut, `plaine` et `oasis` (licence MIT, crédit dans `LICENCE-oasis.txt`). Autres décors possibles : `desert`, `mesa`, `aquatique`, `glace`, `champignons`, `nether`, `end`. Les mondes d'arènes (`world/dimensions/minecraft/xsmp_arenes*` du lobby) sont **effacés et reconstruits à chaque démarrage** : inutile de les sauvegarder.
- **Duel avec son stuff du SMP** : dans le menu des duels du lobby, la tuile dorée **SMP** (à droite des kits). On choisit les manches, puis **Sans mise** (par défaut) ou **Avec mise**, puis le joueur (il doit être au lobby). Défi seulement, sans file d'attente ni ELO. En commande : `/duel <joueur> smp <1|3|5> [mise]`.
  - **Sans mise** : chacun se bat avec une copie de son inventaire du SMP, rien n'est perdu.
  - **Avec mise** : une fenêtre d'échange s'ouvre au lobby. Les objets misés sont retirés de l'inventaire du SMP du perdant à sa prochaine venue, et le gagnant reçoit les deux mises en revenant sur le SMP.
  - La tuile est grisée pour un joueur qui n'a pas encore de stuff sur le SMP. Après la mise à jour, la copie de tout le monde arrive au proxy dès que le SMP a redémarré avec au moins un joueur connecté.
- **Duels à enjeu depuis le SMP** : `/duel enjeu <joueur>` marche toujours comme avant.
- **Réglages des mises** : `duels.enjeu` dans `config.yml` **du SMP** (`enabled`, `remboursement-minutes`). Avec `enabled: false`, la tuile SMP ne propose plus que **Sans mise**.

## Mises à jour

- Le lobby et le SMP se mettent à jour tout seuls, comme avant (installation à chaud).
- **Le proxy aussi**, depuis la 2.0.1 : toutes les 10 minutes, il regarde s'il y a une nouvelle release, la télécharge et remplace son `XSMP.jar`. Velocity ne sait pas recharger un plugin : la nouvelle version s'installe au **prochain redémarrage du proxy**. Les admins sont prévenus en jeu (sur le lobby et le SMP) quand le proxy a une version à installer, ou quand il est en retard.
- Réglages dans `plugins/xsmp/mise-a-jour.properties` du proxy :
  - `restart-when-empty=true` : le proxy redémarre tout seul pour installer la mise à jour dès que personne n'est connecté depuis 2 minutes. **Seulement si ton panel relance le proxy quand il s'arrête** (sinon le réseau reste éteint).
  - `enabled=false` coupe les mises à jour du proxy ; `check-minutes` règle la fréquence.
- La 2.0.0 ne sait pas encore se mettre à jour sur le proxy : pour passer de la 2.0.0 à la 2.0.1 (ou plus), remplace son jar une dernière fois à la main.
- Sur un proxy sous Windows, le jar est verrouillé : la nouvelle version attend dans `plugins/xsmp/`, à mettre à la main (la console le dit).

## Sauvegardes

- **Mondes** (SMP et lobby) : dossier `backups/` à la racine du serveur, à côté des mondes, en fichiers `.zip`. XSMP en fait une à la fermeture au public (`backup.on-close`) et avant chaque redémarrage (`backup.before-restart`), et garde les 5 dernières (`backup.keep`). Sauvegarde manuelle : `/xsmp` → *Réglages*. Tu les récupères avec le gestionnaire de fichiers du panel ou en SFTP.
- **Inventaires** (`/inv`, sauvegardes d'inventaire) : `plugins/XSMP/inventaires.yml` du SMP.
- À sauvegarder aussi sur le proxy : `plugins/xsmp/` (amis, état du réseau, copies d'inventaire). Le lobby n'a presque rien à garder, à part `plugins/XSMP/duels.yml` (stats des duels).

## Dépannage

| Problème | À vérifier |
|---|---|
| « Unable to connect to lobby » / « Can't connect to server » | L'adresse interne et le port du lobby dans `[servers]` de `velocity.toml`. Le lobby est-il allumé ? |
| « Your server did not send a forwarding request to the proxy » | La ligne `xsmp proxy <clé>` n'a pas été tapée sur ce serveur, ou il n'a pas redémarré depuis. |
| « Unable to verify player details » | Les clés ne correspondent pas : recopie la ligne `xsmp proxy ...` affichée par le proxy dans la console du lobby et du SMP, puis redémarre-les. |
| « This server requires you to connect with Velocity » | Normal : le joueur a utilisé l'adresse du lobby ou du SMP. Il doit passer par l'adresse du proxy. |
| Le proxy ne démarre pas | Section `[forced-hosts]` avec les exemples de Velocity : vide-la. Java 25 bien choisi ? |
| Le SMP n'apparaît pas dans le menu du lobby | Le SMP doit être dans `[servers]` de `velocity.toml`, avoir `XSMP.jar` et être allumé. Tant qu'il ne s'est pas présenté, le proxy devine d'après le nom (« lobby » ou « hub » = lobby, tout autre nom = SMP) : un SMP nommé `smp` ou `factions` apparaît donc quand même avec **Rejoindre**. |
| Impossible de se connecter au proxy, alors qu'il est allumé | Sur Pterodactyl, l'adresse affichée dans la console (*Address*) est l'**alias** du nœud et peut être fausse. Connecte-toi avec l'IP publique de la machine (celle du panel, en général) et le port du proxy, et mets aussi cette IP publique dans `[servers]` de `velocity.toml`, puis redémarre le proxy. |
| `0 serveur(s) connu(s)` au démarrage du proxy | Normal avant la première connexion d'un joueur : voir l'étape 5. |
| La tuile SMP reste grisée pour tout le monde | Le proxy est-il à jour ? Le SMP doit avoir tourné une fois avec un joueur connecté depuis la mise à jour. |

## Revenir sans proxy

Sur le lobby et le SMP : remets `online-mode=true` dans `server.properties` et `proxies.velocity.enabled: false` dans `config/paper-global.yml`, puis redémarre. Redonne l'adresse du SMP aux joueurs.
