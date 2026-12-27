# XSMP

Plugin **Paper 26.4.1** (marche aussi en 26.3) pour un SMP vanilla entre potes : horaires d'ouverture gérés en jeu, whitelist maison, rappels avant fermeture, redémarrages propres, mises à jour automatiques depuis GitHub, rangs avec badges, chat avec emojis, et quelques commandes pratiques.

![Badges et emojis](design/apercu-rangs.png)

## Fonctionnalités

### Rangs et badges
Un tag arrondi s'affiche à gauche du pseudo : **au-dessus de la tête**, dans la **tab list** et dans le **chat**. Les images viennent d'un **pack de ressources** imposé par le plugin. Les tags sont dessinés avec [tools.lamico.net/rank-gen](https://tools.lamico.net/rank-gen) (style « Rounded Tag ») puis retouchés : coins arrondis, ombre teintée, icônes maison (outils et sources dans `tools/design/rank-tags`).

| Rang (du plus haut au plus bas) | Tag | Attribution |
|---|---|---|
| **ADMIN** | rouge, couronne | les **ops** et `xsmp.admin`, ou le groupe LuckPerms `admin` (permission `xsmp.rank.admin`, toutes les permissions) |
| **MATHEUX** | doré, π | groupe LuckPerms `matheux` (permission `xsmp.rank.matheux`) |
| **MODO** | bleu, bouclier | groupe LuckPerms `modo` (permission `xsmp.rank.modo`, tu ajoutes ses permissions toi-même) |
| **PREPA** | gris, sablier | tous les autres joueurs acceptés (groupe `default`) |
| **MINORANT** | violet, crâne | **automatique** : le joueur qui a le **plus de morts**. Le tag remplace son rang jusqu'à ce que quelqu'un le dépasse, puis il retrouve son rang. |
| **VOID** | noir, ∅ | **automatique** : les candidats en salle d'attente (pas encore acceptés) |

**Anciens rangs** (Majorant, Maire, MVP) : `/xsmp rangs migrer` (avec confirmation) renomme le groupe `majorant` en `matheux` en lui retirant le `*`, supprime `maire` et `mvp` (leurs joueurs repassent PREPA), crée `admin` (avec le `*`) et `modo`, et te met dans `admin` pour que tu gardes tes droits. À faire **avant** `/xsmp rangs setup`.

- Le compteur de morts démarre avec les statistiques Minecraft déjà existantes. Dans le GUI (`/xsmp` → *Morts & Minorant*), tu peux le modifier pour chaque joueur (+1, -1, valeur exacte) ou tout remettre à zéro.
- **Tuer un autre joueur rachète une mort** : le tueur perd 1 mort (jamais en dessous de 0), ce qui peut lui faire perdre le tag Minorant. Désactivable dans `/xsmp` → *Réglages*.
- Les **coordonnées de mort** (message privé à la mort + `/mort`) se désactivent aussi dans *Réglages*.
- La tab list est triée par rang, et le tag `[AFK]` s'affiche après le pseudo.

### Pack de ressources
- Le pack est hébergé sur le repo **public** [Slipers/XSMP-pack](https://github.com/Slipers/XSMP-pack). Il n'y a **aucun port à ouvrir**. Au démarrage, le plugin vérifie que le pack en ligne est bien identique au sien.
- Autres modes possibles (`resource-pack.hosting`) : `SERVEUR`, hébergé par le plugin sur un 2ᵉ port à ouvrir, ou `URL`, un lien de ton choix.
- Le pack est **obligatoire** : un joueur qui le refuse est déconnecté avec un message qui explique comment l'activer (les admins ne sont jamais déconnectés).
- Si le téléchargement échoue, le joueur est prévenu sans être déconnecté. Tu peux changer ce comportement avec `resource-pack.kick-on-failure`. `/xsmp pack` affiche l'état du pack et te le renvoie.
- Du lobby au SMP, le jeu ne recharge pas le pack : il l'a déjà.

### Chat
- Format : `[badge] Pseudo » message`, avec le pseudo à la couleur du rang. Au survol : le rang. Au clic : message privé.
- **Emojis** : `:sob:`, `:joy:`, `:fire:`, `:heart:`, `:skull:`… (12 emojis, alias français comme `:mdr:` ou `:pleure:`). Ils s'autocomplètent avec Tab, et `/emojis` les liste.
- **Mentions** : écris `@pseudo` dans un message. Le pseudo est mis en valeur, et le joueur entend un son et voit qui l'a mentionné. Si le joueur est AFK, l'auteur est prévenu. `@tous` mentionne tout le monde (permission `xsmp.chat.mention.everyone`, ops).
- **Connexions discrètes** : le chat n'annonce pas qui se connecte ou se déconnecte, sauf la toute première venue d'un nouveau joueur. Pour les annoncer (avec le badge) : `/xsmp` → *Réglages* → *Annoncer les connexions*.
- `/annonce <message>` (ops) : grand message encadré, titre à l'écran et son. Le message accepte MiniMessage et les emojis.

### Logo et liste des serveurs
Dans la liste des serveurs Minecraft, XSMP affiche le **logo XSMP** en icône à côté du MOTD (ouvert / fermé). Le logo complet (1024 px, pour Discord ou les annonces) est dans `design/logos/logo-b-nuit.png`. Pour mettre une autre image : dépose-la dans `plugins/XSMP/server-icon.png` (carrée, elle est réduite en 64 × 64) puis `/xsmp reload`. Désactivable dans `/xsmp` → *Réglages* → *Logo dans la liste des serveurs* (`access.motd.icon`). Pendant la période de Noël, l'icône devient le **logo de Noël** (`design/logos/logo-noel.png` : bonnet sur le X, neige, sucre d'orge ; généré par `tools/design/ChristmasLogo.java`).

### Thème de Noël (du 1er décembre au 6 janvier)
`/xsmp` → *Réglages* → *Thème de Noël* (section `christmas` de config.yml) :
- **Préfixe et nom du serveur** aux couleurs de Noël (rouge, blanc, vert, ❄) dans tous les messages, **MOTD** « Joyeuses fêtes ! » (`motd-open-noel` / `motd-closed-noel`), logo de Noël et **tab list** avec compte à rebours (`tablist.header-noel`, balise `<noel>` : *Noël dans 7 jours*, réveillon, *Joyeux Noël*, *Nouvel An dans 3 jours*, *Bonne année*).
- **Neige** : des flocons tombent autour des joueurs dehors dans le monde normal (chacun peut les couper dans `/parametres`).
- **Cadeau du jour** à la première connexion de chaque jour : 3 objets au hasard parmi biscuits, tartes à la citrouille, gâteau, fusées, bougies rouges et vertes, boules de neige, carottes dorées, baies, pousses de sapin, lanternes, miel. Le 25 décembre : 5 objets en double et un disque de musique. Titre, message et « Vive le vent » sur des cloches. Rien qui change l'équilibre du jeu.
- **25 décembre** : vœux à tout le serveur (titre + musique) et sur Discord (annonces).
- **Nouvel An** : compte à rebours des 10 dernières secondes le 31 à 23:59:50, puis « Bonne année » et feu d'artifice **sans dégâts** autour de chaque joueur, et vœux sur Discord.
- `/noel` : compte à rebours et état du cadeau du jour. Boutons de test dans le menu (cadeau, feu d'artifice, musique).

### Tab list
En-tête et pied de la liste des joueurs : nom du serveur, état (ouvert jusqu'à…, ou fermé avec la date de réouverture), joueurs connectés, ping, TPS, heure et Minorant actuel. Les textes se modifient dans `tablist` (config.yml).

### Notifications Discord
`/xsmp` → **Discord** : colle le lien d'un webhook Discord, envoie un message de test et **choisis les notifications** à envoyer :
- démarrage et arrêt du serveur ;
- ouverture et fermeture au public ;
- redémarrages, sauvegardes et mises à jour ;
- nouveaux joueurs, et si tu les actives connexions et déconnexions (coupées par défaut ; rien n'est annoncé quand le serveur est fermé : les joueurs whitelistés entrent discrètement) ;
- morts, nouveau Minorant et progrès ;
- annonces et messages du chat.

Les mentions `@everyone` sont toujours bloquées.

### Sauvegardes, redémarrage de nuit, monde figé
- **Sauvegarde des mondes** en `.zip` dans `backups/` quand le serveur ferme au public, et juste avant chaque redémarrage. Les 5 plus récentes sont gardées (réglable). Elle contient aussi les joueurs (inventaires, statistiques, progrès) et les réglages du monde. Le serveur n'est pas bloqué pendant la copie. Tu peux aussi lancer une sauvegarde depuis `/xsmp` → *Réglages*.
- **Redémarrage chaque nuit**, à 05:00 par défaut, avec un préavis de 10 min. L'heure se règle dans *Réglages*. **Seulement si le serveur est ouvert** à cette heure-là : fermé, il n'y a ni redémarrage ni annonce, et si le serveur ferme pendant le compte à rebours, il est annulé (`restart.daily.only-when-open`). `/restartwhen` donne le prochain vrai redémarrage.
- **Monde figé** : quand le planning ferme le serveur (en semaine par exemple), le monde est figé comme avec `/tick freeze`. Le temps ne passe plus, les cultures ne poussent pas et les mobs ne bougent plus. Les joueurs de la whitelist peuvent quand même se connecter, et tout repart à la réouverture.

### Horaires d'ouverture + whitelist
- **Créneaux d'ouverture** définis dans un GUI (`/xsmp`) : jour, heure et minute d'ouverture et de fermeture. Un créneau peut couvrir plusieurs jours (ex : *vendredi 12:00 → lundi 00:00*).
- En dehors des créneaux, le serveur est **fermé** : seuls les joueurs de la **whitelist XSMP** (et les ops) peuvent se connecter. Cette whitelist est propre au plugin, la whitelist vanilla n'est pas utilisée.
- **Quatre modes** : *Planning automatique*, *Toujours ouvert*, *Fermé (whitelist)* et ***Vacances de Noël*** : le serveur reste ouvert sans interruption jusqu'à une date (par défaut le **4 janvier à 0 h**, la nuit de la rentrée), puis repasse tout seul en *Planning automatique*. Date à changer dans *Horaires d'ouverture* → *Vacances* ou avec `/xsmp vacances <date>` (`4/1`, `04/01/2027`, `3/1 22h`), `/xsmp vacances stop` pour revenir au planning tout de suite.
- Aperçu de la semaine jour par jour dans le GUI.
- **MOTD** dans la liste des serveurs : `● Ouvert jusqu'à lundi à 00:00` / `● Fermé · réouverture vendredi à 12:00`.

### Rappels et fermeture
- Rappels dans le chat (avec un son) avant la fermeture, par défaut **1 h, 30 min, 15 min, 5 min, 1 min et 30 s**. Tu peux les ajouter, les modifier ou les supprimer dans le GUI.
- **Compte à rebours** en gros titre les 5 dernières secondes (durée réglable).
- À la fermeture, les joueurs hors whitelist sont **déconnectés avec un message** qui indique la date de réouverture. Ceux de la whitelist restent connectés.
- Si la fermeture n'était pas prévue (passage en mode *Fermé*, créneau modifié), les joueurs ont 15 s de préavis (réglable).

### Redémarrage et mises à jour
- `/xsmp restart <temps>` : compte à rebours adapté au délai (messages dans le chat, puis boss bar pour les 5 dernières minutes, puis titres). Le plugin cherche et télécharge la dernière version, déconnecte les joueurs avec un message, sauvegarde les mondes, puis s'arrête proprement (le panel relance le serveur).
- **Mises à jour sans redémarrage** : toutes les 10 minutes (et à chaque démarrage), le plugin regarde s'il y a une nouvelle release. Si oui, il la télécharge et **l'installe à chaud** : il se décharge et se recharge en une seconde, sans redémarrer le serveur ni déconnecter personne. Les admins connectés sont prévenus (et Discord). L'installation attend la fin d'un redémarrage prévu, d'une sauvegarde, ou d'une fermeture imminente. Si la nouvelle version n'arrive pas à démarrer, l'ancienne est remise en place automatiquement.
- `/xsmp reload` : recharge la config et fait la même chose tout de suite.
- Pour revenir à l'ancien fonctionnement (installation au prochain redémarrage), mets `updater.hot-reload: false` ou décoche *Mises à jour sans redémarrage* dans *Réglages*.

### TopLuck (anti x-ray)
`/xsmp topluck` ouvre un classement des joueurs selon leur « chance » aux minerais rares (diamants, émeraudes, débris antiques), avec un **score de chance** sur 100 : 0-24 *Normal*, 25-49 *À surveiller*, 50-74 *Suspect*, 75+ *Très suspect*.
- **Suivi en direct** (la vraie mesure) : pour chaque filon miné, XSMP regarde s'il était **visible** (une grotte, de l'eau, de la lave, un trou fait par quelqu'un d'autre le montrait) ou **caché** (le joueur a creusé lui-même jusqu'à lui sans pouvoir le voir). Trouver plein de diamants dans les grottes est normal et **ne fait pas monter le score** ; un x-ray creuse droit vers des filons cachés. Seuil suspect : 10 filons de diamants cachés pour 1000 blocs minés (un mineur normal en galerie en trouve environ 1). Calculé sur tout le suivi et sur les 7 derniers jours (un joueur qui se met au x-ray n'est pas noyé par son ancien minage).
- **Statistiques Minecraft** (tout l'historique, joueurs hors ligne compris, d'avant le suivi) : elles ne savent pas d'où viennent les minerais, elles donnent donc au plus *À surveiller*, et seulement si les diamants dépassent de loin les autres minerais minés (un joueur qui mine dans les grottes ramasse aussi du fer, du charbon, du cuivre...).
- Pour chaque joueur : la raison du score, ses filons cachés / visibles, ses statistiques Minecraft et ses derniers filons (avec les coordonnées, cachés ou visibles).
- Clic sur un joueur : se téléporter à lui, voir son inventaire ou son coffre de l'Ender, ou le détail dans le chat (avec boutons [TP] vers chaque filon trouvé).
- **Alertes** : quand un joueur atteint *Suspect*, les admins connectés sont prévenus (et Discord, notification *Alertes TopLuck*). Seuils réglables dans `config.yml` (section `topluck`).
- C'est un indice pour aller vérifier (bouton [TP] vers le filon), pas une preuve.

### Connexion & arrêt
Réglable dans `/xsmp` → *Monde* → *Connexion & arrêt*. Invincible = Résistance V (aucun dégât, sauf le vide et `/kill`).
- **Avant l'arrêt** : les **5 dernières secondes** avant que le serveur s'éteigne (redémarrage XSMP, `/stop`, `/restart`), tout le monde est invincible, pour que personne ne meure à cause d'un lag ou d'un bug. `/stop` et `/restart` (console, panel ou jeu) attendent ces secondes avant d'éteindre ; les retaper éteint tout de suite. L'effet est retiré à la connexion suivante.
- **À la connexion** : **3 secondes** d'invincibilité à chaque connexion, le temps que le monde charge.

### Coffres de mort
À la mort, le stuff du joueur (et son XP) est rangé dans un **coffre protégé** là où il est mort, avec un **hologramme** au-dessus : à qui il est, le temps restant et les objets perdus.
- **Personne dans la zone** (10 chunks autour du coffre par défaut) : le coffre est en sécurité, le temps ne s'écoule pas.
- **Le joueur entre dans la zone** : il a **5 minutes** pour ouvrir son coffre (compte à rebours sur l'hologramme et dans la barre d'action).
- **Délai écoulé** : le coffre perd **1 objet au hasard par minute** passée dans la zone sans l'avoir ouvert. S'il sort de la zone, tout se met en pause.
- Le mort retrouve ses objets **à leur place** dans l'inventaire (armure comprise).
- **Accès** (réglable) : par défaut **tout le monde** peut ouvrir le coffre pour se servir ou le casser (le contenu tombe au sol), et le mort est prévenu. Sinon, seul le mort (et les admins, Maj + casser) peut y toucher. Les explosions, entonnoirs et withers ne peuvent jamais le casser ni le vider.
- Réglable dans `/xsmp` → *Monde* → *Coffres de mort* ou `/xsmp coffres` : zone, délai, intervalle des pertes, qui déclenche le compte à rebours (le mort seulement ou n'importe quel joueur), XP. Le menu liste aussi les coffres en attente (TP, contenu, suppression).
- Si les coordonnées de mort sont désactivées, le joueur doit retrouver son coffre tout seul. Sinon, il reçoit ses coordonnées et la distance s'affiche pendant le compte à rebours. `/mort` montre l'état de ses coffres.

### Anti-déco combat
Au SMP, un coup donné à un joueur ou reçu d'un joueur (à la main, à l'arc, à la potion, à la TNT, par son loup...) met les deux **en combat pendant 15 secondes**, relancées à chaque coup. Le compte à rebours s'affiche en bas de l'écran.
- **Se déconnecter en combat = mourir** : le stuff part dans le **coffre de mort** comme pour une mort normale, l'adversaire compte comme le tueur, et le chat annonce « s'est déconnecté en plein combat ». Le joueur est prévenu à son retour.
- **En combat, pas de fuite** : `/home`, `/lobby`, `/serveur`, les profils, `/afk`, les duels et le menu plein écran sont refusés jusqu'à la fin du compte à rebours (liste `combat-log.blocked-commands` dans `config.yml`).
- **Ne comptent pas** : une expulsion (admin, anti-triche...), l'arrêt du serveur, un envoi au lobby décidé par XSMP (fermeture, redémarrage), les duels, et les coups sans dégâts (boule de neige, œuf).
- Réglable dans `/xsmp` → *Monde* → *Coffres de mort* : activé ou non, durée du combat (5 à 60 s).

### Apparition des mobs
Dans `/xsmp` → *Monde* ou avec `/xsmp mobs`, règle **séparément** combien de mobs passifs (animaux, poissons, chauves-souris, axolotls...) et de mobs agressifs (zombies, squelettes, creepers, araignées...) apparaissent naturellement, en **% du normal** (100 % = vanilla, de 0 à 500 %). Effet immédiat dans tous les mondes, sans redémarrage, gardé dans `config.yml` (section `mobs`). **XP de l'élevage** : une reproduction d'animaux donne **3 fois plus d'XP** que d'habitude par défaut (3 à 21 points au lieu de 1 à 7), réglable de 0 à 1000 % dans le même menu ou avec `/xsmp mobs xp <%>` (`mobs.breeding-xp-percent`).
- Pas assez de vaches ? Monte les passifs. Trop de monstres la nuit ? Baisse les agressifs.
- Baisser les passifs n'enlève pas les animaux déjà là (ça empêche seulement d'en faire apparaître d'autres) ; les monstres en trop, eux, disparaissent d'eux-mêmes.
- Les spawners ne sont pas touchés. Au-dessus de 200 %, attention au lag.

### Jeu de vocabulaire
Toutes les **5 minutes**, le chat donne **3 mots en français** (avec une barre en haut de l'écran : les mots et le temps restant). Le premier joueur qui envoie **toutes les traductions anglaises** gagne : le chat affiche son pseudo et son temps (« ★ Steve a trouvé les 3 mots en 8,4 s ! »), puis les réponses.
- On répond dans le chat, tout en une fois (`sun, comet, mist` ou `sun comet mist`) ou mot par mot. Chacun voit en privé ce qui est juste (✔) ou faux (✖). **Les réponses ne sont vues que par celui qui les écrit** : un message qui contient une bonne réponse n'est jamais montré aux autres (impossible de souffler).
- Orthographe **exacte**, mais majuscules, accents, `the / a / an / to` au début et le texte entre parenthèses ne comptent pas (`the Big Dipper (US)` → `big dipper`). Un même mot français écrit sur plusieurs lignes accepte toutes ses traductions (étoilé → `starlit` ou `starry`).
- **Récompense** : 30 points d'XP et le tag **✎ Polyglotte** après le pseudo (tab list, au-dessus de la tête, chat), porté par le joueur qui a le **meilleur temps du serveur** (record absolu) jusqu'à ce que quelqu'un fasse mieux. Personne n'a tout trouvé à temps (60 s) : les réponses sont données et le plus proche est cité.
- `/vocab` : la question en cours (ou le temps avant la prochaine), tes victoires et ton record. `/vocab top` : classement (victoires, meilleur temps).
- **Listes de mots** : dans `plugins/XSMP/vocabulaire.yml`, une ligne `anglais = français` par mot. Par défaut : *Le monde et la météo* (≈ 170 mots). Les proverbes et réponses de plus de 4 mots ne sont jamais demandés.
- Tout se règle dans `/xsmp` → *Mini-jeux* → *Vocabulaire* (ou `/vocab menu`) : délai, nombre de mots, temps de réponse, joueurs minimum (pas AFK ni en vanish), fautes de frappe tolérées, indice (première lettre), barre de temps, XP, tag. On y choisit la liste utilisée (ou toutes mélangées), on crée des listes et on ajoute / retire des mots sans toucher au fichier. Bouton pour poser une question tout de suite.

### Candidatures (whitelist sélective) et factions
**Désactivé par défaut** : après la mise à jour, rien ne change pour les joueurs. Pour l'activer :
1. `/xsmp` → *Candidatures & factions* → *Formulaire* : crée tes questions (ou charge le **formulaire d'exemple** et adapte-le). Le formulaire est vide au départ et les candidatures ne peuvent pas être activées sans au moins une question.
2. *Candidatures & factions* → *Réglages* : clique sur l'interrupteur pour **activer**. Les joueurs connectés sans candidature acceptée sont alors **déconnectés** : en revenant, ils arrivent en salle d'attente et remplissent le formulaire (leur stuff et leur position sont mis de côté, puis rendus à l'acceptation). Les admins ne sont pas concernés.

Un joueur sans candidature acceptée arrive dans une **salle d'attente façon file d'attente 2b2t** : en **spectateur** (pas de corps visible), immobile, dans le **vide de l'End** (monde `xsmp_file_attente`, loin du dragon), invisible des autres, avec un titre **CANDIDATURE**. Il est **isolé** : chat vidé à l'arrivée, il ne voit ni les messages des joueurs, ni les connexions, morts, progrès, annonces ou messages privés, et personne ne voit les siens. Le monde n'est chargé que quand quelqu'un attend. Les admins (op ou `xsmp.admin`) sont exemptés.
- **Formulaire dans un menu vanilla** (dialogue du jeu, façon Donut SMP) : un écran d'accueil, puis une question par écran. Réponse libre dans un **champ de texte** (jusqu'à 250 caractères, sur plusieurs lignes au-delà de 60), **Oui / Non**, **choix multiple** (boutons A, B, C...) et **règlement** affiché en entier avec **J'accepte / Je refuse** en bas (refuser déconnecte et oblige à refaire le formulaire). Le bouton *J'accepte* ne s'active qu'après un **temps de lecture** réglable (`applications.rules-delay`, 10 s par défaut). Échap ne ferme pas le formulaire ; le bouton *Fermer* le referme et `/candidature` le rouvre.
- **Règlement modifié = à réaccepter** : quand tu changes le règlement (pages ou titre de la question *Règlement*, en jeu ou dans l'éditeur web), chaque joueur **sauf les admins** doit le relire et l'accepter **à sa prochaine connexion** (ceux qui sont connectés sont prévenus avec un lien pour le lire tout de suite). En attendant, il ne peut ni bouger, ni casser, ni parler, ni taper de commande. Refuser le déconnecte **sans rien lui faire perdre** : il recommence en revenant. Les joueurs déjà là au moment de la mise à jour comptent comme ayant accepté le règlement actuel. Tout le monde peut le relire avec `/reglement`. Se coupe dans *Réglages* → *Réaccepter le règlement modifié* (`applications.rules-reaccept`). Suivi dans `plugins/XSMP/reglement.yml`.
- **Réponse éliminatoire** : pour une question Oui / Non ou à choix, certaines réponses sont marquées. Par défaut, la candidature est juste **signalée ⚠** aux admins (le candidat ne voit rien). Avec `applications.auto-refuse: true` (*Réglages* → *Refus automatique*), elle est refusée tout de suite, sans dire au candidat quelle réponse a posé problème.
- **Récapitulatif** compact (une ligne par réponse) avec **Envoyer**, **Modifier une réponse** (liste des questions) et **Tout recommencer**. Après l'envoi, le joueur est déconnecté avec son numéro de candidature (ex : `#E89730`). En se reconnectant il revient en salle d'attente et voit l'état dans le menu : position dans la file, admins connectés, consultée ou non, avancement réglé par l'admin, message de l'équipe, ses réponses.
- **Avec un lobby** (réseau Velocity) : le nouveau joueur remplit le même formulaire **au lobby**, sans passer par le SMP. Le bouton de l'onglet *Jouer* affiche *Candidater*, puis *Suivre ma candidature*, puis *Rejoindre* une fois accepté ; `/smp` et `/candidature` font pareil. Rien ne le déconnecte : il attend la réponse au lobby, où il est prévenu. La candidature part même si personne n'est sur le SMP ou s'il redémarre.
- **Aperçu** : les admins voient le formulaire exactement comme un candidat (*Formulaire* → *Aperçu*, ou *Aperçu* sur une question), sans rien enregistrer.
- **Côté admin** : message cliquable, title et son à l'arrivée d'une candidature (rappel à la connexion si tu étais hors ligne). `/xsmp candidatures` : onglets *En attente / Acceptées / Refusées / Toutes*, réponses du joueur, avancement visible par le candidat, discussion avec le candidat, note privée. **Accepter** en choisissant sa faction, **refuser** avec un motif et un délai (tout de suite, 1 h, 24 h, 7 j, 30 j, durée libre ou jamais).
- **Discussion avec le candidat** : si une candidature demande des précisions, ouvre-la → **✉ Discussion**, écris ton message et laisse cochée la case **« Nécessite une plus grande attention »** (nouvel état, visible par le candidat). Connecté, le joueur le lit tout de suite ; sinon la discussion s'ouvre **à sa prochaine connexion**, et il répond dans le menu (3 messages d'affilée au plus, ensuite il attend ta réponse). Chaque réponse t'arrive en message cliquable **[Lire]** (avec title et son), et à ta connexion tu as un rappel des réponses non lues. Un ✉ doré marque ces candidatures dans la liste. Quand tu as tes réponses, *Repasser « En cours d'examen »*. Aussi en commande : `/xsmp candidatures message <joueur> <texte>`.
- **Anciens joueurs** : eux aussi passent par la candidature, mais leur stuff, XP, vie, effets et position sont mis de côté et rendus à l'acceptation. Un nouveau joueur apparaît au point de sa faction (ou au spawn).
- **Accueil** à l'acceptation : title BIENVENUE, son, feux d'artifice sans dégâts et annonce au serveur avec sa faction (chacun désactivable).
- **Factions** : nom, couleur, tag coloré après le pseudo (tab list, au-dessus de la tête, chat) ou étiquette visible des admins seulement, point d'apparition (arrivée et réapparition sans lit), chat de faction (message commençant par `!`). Dans le menu d'une faction : liste des **membres** (en retirer un) et **➕ Ajouter un joueur** (connecté ou par pseudo) sans passer par le formulaire.
- **Wilderness** : faction toujours présente pour ceux qui veulent **jouer solo** (à choisir à l'acceptation ou via *Ajouter un joueur*). Pas de chat de faction, impossible à supprimer ; chacun peut avoir un territoire perso par le rituel.
- Questions et factions dans `plugins/XSMP/candidatures.yml`, dossiers dans `candidatures-data.yml` : tout se règle dans le menu, inutile d'y toucher.

#### Éditeur web (comme l'éditeur LuckPerms)
Le formulaire et les réglages des candidatures se modifient aussi depuis un navigateur, sur [slipers.github.io/XSMP-web](https://slipers.github.io/XSMP-web/) ([démo](https://slipers.github.io/XSMP-web/#demo)) :
1. `/xsmp web` (ou le bouton **✎ Éditeur web** dans *Candidatures & factions*, *Formulaire* et *Réglages*) donne un lien cliquable dans le chat.
2. Sur le site : questions (glisser-déposer, 4 types, choix, réponses éliminatoires, pages du règlement avec mise en forme), réglages et messages, avec un **aperçu en direct** de ce que voit le candidat (questions, règlement, récapitulatif, écrans). En jeu, le bouton **Aperçu** du panneau montre le vrai formulaire en menus vanilla.
3. **Enregistrer** donne une commande `/xsmp web <code>` : en jeu, le récap des changements s'affiche avec **[Appliquer]** / **[Annuler]**. Rien ne change avant le clic sur Appliquer.

Le lien ne sert qu'une fois et expire au bout d'une heure (`web-editor.expire-minutes`). Les données passent par [pastes.dev](https://pastes.dev) : uniquement les questions et les réglages, jamais de pseudo, de réponse ni de secret. Le navigateur garde un brouillon : si le lien expire, rouvre `/xsmp web` et clique sur « Reprendre ». Les menus en jeu restent disponibles.

### Territoires et rituel de l'Étoile (`/claim`)
Un territoire se compte **par chunk** (16×16, toute la hauteur). Il appartient à une **faction**, ou au joueur lui-même s'il joue sans faction (territoire perso, qui **rejoint sa faction** s'il en intègre une plus tard). On l'obtient par un petit rituel :
1. **L'autel** : un admin se place où il veut et fait `/xsmp rituel placer` pour le premier. L'**Observatoire du Géomètre** (11×11, quartz et cuivre, rose des vents, magnétite au centre, quatre piliers) est bâti sous ses pieds. Il est protégé (casse, explosions, feu, pistons) et personne ne peut claim les chunks qu'il touche. Les **boussoles** de tous les joueurs pointent vers l'**autel intact** (le spawn du monde ne bouge pas).
2. **Le rituel** : **de nuit**, avec **un autre membre** de sa faction à côté (seul pour un joueur solo), un joueur **jette une Étoile du Nether** sur la magnétite de l'**autel intact**. L'étoile s'élève et les piliers s'éveillent un à un, puis **les gardiens de l'autel** attaquent (voir plus bas). S'ils sont vaincus, la foudre tombe (sans dégâts) : le territoire reçoit **32 crédits** et celui qui a jeté l'étoile le **Compas du Géomètre**. Tout le serveur est prévenu. Si l'autel refuse, il repousse l'offrande en disant pourquoi. **Réussi ou raté, chaque rituel use l'autel** : le premier le brise (voir *L'autel qui s'use* plus bas).
3. **Le bornage** : compas en main (objet décoratif avec sa texture, lié au joueur), **clic droit** ajoute ou retire le chunk où il est (les bords de la sélection s'affichent en doré, le territoire en vert), **accroupi + clic droit** ouvre la sélection pour l'**envoyer aux admins**. Un chunk coûte 1 crédit. La sélection doit être d'un seul bloc, collée au territoire. Seul un joueur qui a fait le rituel peut envoyer.
4. **Le jugement** : `/xsmp claims` → la demande → **Avancement** (Reçue → Consultée → En cours d'examen → Plus grande attention → Décision imminente, comme les candidatures : les joueurs du territoire sont prévenus), **Discussion** (messages avec les joueurs du territoire, prévenus en jeu ou à leur connexion ; case pour passer en « plus grande attention »), **Y aller et voir les chunks** (téléporte au milieu de la demande et montre pendant 60 s, visibles de très loin et à toi seul, des murs de particules **dorés** autour des chunks demandés, des colonnes de lumière aux coins, le territoire du demandeur en **vert** et les autres en **rouge** ; aussi *Montrer les chunks d'ici* ou `/xsmp claims montrer <id>`), *Les chunks*, **Accepter** ou **Refuser** (avec un motif). Accepté : les chunks sont au territoire et le joueur reçoit un message. Refusé : **l'offrande est rendue** (à la prochaine connexion s'il est absent), le pacte est rompu, ses crédits sont retirés et le territoire redescend d'un palier : il faut refaire le rituel. Les crédits non utilisés restent pour s'agrandir plus tard (un refus d'agrandissement rend juste les crédits).
- **Suivi joueur** : `/claim` (menu vanilla) montre le territoire, les crédits, la demande en cours avec son **avancement** et la **discussion avec les admins** (`/claim suivi`, `/claim discussion` ; 3 messages d'affilée max sans réponse), ou la dernière décision, la sélection, et la distance et la direction de l'autel intact (sans coordonnées). Les admins connectés sont prévenus des messages ([Lire]), et rappelés à la connexion des demandes en attente et des réponses non lues. `/claim livre` redonne le livre, `/claim bords` montre les bords du chunk 10 s. Les **admins** n'ont aucune limite : sélection de la taille voulue, sans crédits ni `claims.max-chunks`. `/claim autoriser <joueur>` laisse un joueur hors du territoire **casser et poser des blocs** (pas ouvrir les coffres ni toucher aux animaux) ; `/claim retirer <joueur>` l'enlève, `/claim autorises` donne la liste. Compas perdu : clic droit sur la magnétite d'un autel encore debout.
- **L'autel qui s'use** : chaque cérémonie (rituel de l'Étoile ou d'un palier, gagné ou perdu, et Passage du Compas) use l'autel d'un cran, **une fois achevée** : une cérémonie déjà commencée va toujours au bout. Avant chaque cérémonie, les joueurs sont prévenus de ce qu'elle fera à l'autel, et chaque cran se voit :
  1. **Brisé** : l'autel s'effondre en quelques secondes. Les piliers basculent, leurs ampoules tombent au sol, le cuivre s'oxyde et la mousse gagne. Il **n'accepte plus l'étoile**, mais il entend encore **les paliers** et le **Passage du Compas**, et une météorite fait tomber un nouvel autel (voir plus bas).
  2. **Usé** : un grondement, puis le haut d'un moignon s'effrite en éclats de quartz. L'usure gagne le sol du bord vers le centre : le cuivre est tout vert, la calcite fend le quartz, la mousse et l'herbe poussent. Paliers et passage encore possibles.
  3. **Épuisé** : les moignons s'effritent encore, des dalles de cuivre se descellent, de l'herbe, des fougères et des toiles d'araignée apparaissent, et le socle d'améthyste se ternit. **Plus de paliers** : seul le Passage du Compas s'y fait encore.
  4. **Mort** : la magnétite **éclate** et l'esprit de l'autel monte au ciel. Les moignons tombent presque à ras du sol, la nature reprend tout (herbe, fleurs, bourgeons d'améthyste). Les ruines ne sont plus qu'un **décor** : plus protégées, plus comptées comme autel. Les joueurs peuvent les **casser pour récupérer les blocs** (quartz, cuivre, améthyste…) et les retirer complètement, et les chunks peuvent être claim.

  Les autels déjà brisés avant cette mise à jour reprennent au cran 1 : les rituels passés ne comptent pas. Au cran 1, l'autel est un tas de **ruines qui restent** et sont toujours protégées. Aussitôt, une **météorite** traverse le ciel pendant une dizaine de secondes : chaque joueur de l'Overworld la voit passer au-dessus de lui (particules visibles de loin, son lointain, message « lève les yeux »), puis elle s'écrase à **1000 à 1500 blocs** de l'ancien autel, dans un beau biome (plaines, prairie, cerisiers, forêt de fleurs…), loin des territoires et des autres autels. Le nouvel autel intact s'y bâtit au cœur d'un **sanctuaire doré** : un biome perso de 40 blocs de rayon (herbe et feuilles ambrées, eau turquoise, ciel pêche, brume dorée, lucioles, musique des cerisiers) semé de fleurs. Tout le serveur est prévenu (avec la direction), et les boussoles pointent vers lui. Le biome vient d'un datapack que le plugin installe tout seul : **il faut redémarrer une fois le serveur** après la mise à jour pour qu'il existe (sans lui, l'autel tombe quand même, sans le biome).
- **Les paliers** : après l'Étoile, chaque nouveau rituel demande une offrande plus chère, qui rapporte **+2 crédits**, soit 2 chunks (`claims.ritual.credits-per-tier`) : 32, 64, 128, 256, 512, puis 1024 lingots de fer, et enfin 32 diamants. Ensuite, l'autel redemande 32 diamants à chaque fois. Les paliers se font sur **n'importe quel autel qui les entend encore** (intact, brisé ou usé), et l'usent d'un cran comme les autres cérémonies. Les membres présents peuvent **additionner leurs objets** sur l'autel (« 64 / 1024 »), et le surplus est rendu. Les piles déjà posées ne sont pas effacées par le nettoyage du sol, et restent 5 minutes de plus à chaque ajout. Celui dont l'objet complète l'offrande devient arpenteur et reçoit le compas. Le menu **Paliers du rituel** (`/claim`) montre les paliers franchis (✔), le prochain (➤) et ceux qui suivent.
- **Les gardiens de l'autel** (`claims.ritual.battle`) : chaque offrande (l'étoile comme les paliers) est défendue par **3 vagues**, de plus en plus dures et réglées sur le nombre de membres présents :
  - vague 1 : zombies et squelettes (24 mobs à 2 défenseurs) ;
  - vague 2 : zombies et squelettes en fer, vindicateurs, pillards, plus un ravageur à partir de 2 défenseurs (27 mobs à 2 défenseurs) ;
  - vague 3 : le boss **L'Arpenteur Spectral**, qui appelle des serviteurs à mi-vie et au quart (8 à chaque fois à 2 défenseurs).

  Le nombre de mobs grandit avec les défenseurs présents et se règle en % (*Réglages* → *Taille des vagues*, `claims.ritual.battle-size`, de 25 à 400 %). Les gardiens sont **en surbrillance** (visibles à travers les murs), ne brûlent pas au soleil, ne se battent pas entre eux et ne lâchent rien. Une barre de boss suit la vague. Si **tous les défenseurs meurent ou s'éloignent** plus de 10 s, ou si le combat dépasse 10 min, **l'offrande est perdue**. Un redémarrage du serveur pendant le combat la rend. Le rituel est refusé si le monde est en Paisible.
- **L'Arpenteur Spectral** : le tout premier géomètre, un spectre encapuchonné armé d'une grande faux (modèle 3D animé : il flotte, frappe, encaisse, s'effondre). Il a 750 PV, plus 250 par défenseur supplémentaire. De près, il **fauche large** ou **abat sa faux**. De loin, il a ses pouvoirs :
  - **Rayon du Méridien** : une orbe suit un joueur, se fige, puis tire droit sur 32 blocs ;
  - **Onde de Bornage** : il s'élève, retombe, et une onde court au sol jusqu'à 14 blocs, il faut la sauter ;
  - **Chaînes d'arpenteur** : elles accrochent les joueurs éloignés et les ramènent à lui ;
  - **Tablettes** : elles quittent son orbite une par une (4, puis 5 en rage) et suivent un joueur ;
  - **Éclipse** : obscurité.

  À mi-vie, il entre en **rage** (plus rapide, plus fort). À 50 % puis à 25 %, il appelle des serviteurs. Il ne craint ni le feu, ni les chutes, ni la noyade, et les flèches et explosions lui font moins de dégâts.
- **Son butin**, pour chaque défenseur : un **trophée 3D** gravé à son nom et à la date, à poser chez soi, et 4 à 6 **éclats d'éclipse**. Une fois sur trois, l'un d'eux reçoit la **Faux du Méridien** (une lame qui frappe d'un peu plus loin qu'une épée). Les éclats servent aussi à fabriquer la faux (7 éclats, une houe en netherite, un bâton de breeze) ou un trophée (3 éclats, un bloc d'améthyste, 3 ardoises polies) : les recettes sont dans le livre de recettes. La première victoire donne le compagnon **Mini-Arpenteur**.
- **Le Passage du Compas** : un arpenteur peut transmettre son compas à un autre membre de sa faction. Il clique sur la magnétite **compas en main**, ou passe par `/claim` → *Passer le compas*, puis choisit l'héritier, qui doit être près d'un autel encore debout (même épuisé) et **accepter** dans les 60 s. Le passage use l'autel d'un cran, comme un rituel. Le compas s'élève au-dessus de la magnétite, une rose des vents s'allume au sol, l'aiguille s'affole puis désigne l'héritier, et le compas vole jusqu'à lui. L'héritier devient arpenteur et le donneur ne l'est plus. Délai : **un passage par territoire toutes les 24 h** (`claims.ritual.passage-cooldown-hours`). Si l'héritier s'éloigne ou se déconnecte, le compas revient au donneur.
- **Le livre** : le *Traité de l'Arpenteur* raconte la légende de l'autel et explique le rituel, l'usure de l'autel et la météorite, les gardiens, les paliers et le passage. Il ne donne **aucune coordonnée** : la boussole mène à l'autel intact. Il est donné une fois à chaque joueur, à l'acceptation de sa candidature, ou à sa prochaine connexion pour les anciens. Les exemplaires déjà donnés se **mettent à jour** tout seuls (à la connexion, ou quand on ouvre un vieux livre).
- **Protection** dans le territoire (chacune désactivable) : construire/casser, coffres, portes et leviers, animaux, explosions, feu. Les membres et les admins ne sont pas bloqués.
- **Gestion admin** (`/xsmp claims`, ou menu de la faction → *Territoire & crédits*) : crédits, **Paliers du rituel** (voir le palier, **remettre à l'Étoile**, ±1 palier, sans toucher aux crédits ni aux chunks), **claim gratuit** du chunk où tu es, liste des chunks (s'y téléporter, retirer), tout retirer, territoires perso des joueurs solo. **Autels du rituel** (`/xsmp rituel`) : aller à l'autel intact, **liste de tous les autels** (intact en tête, puis les ruines, avec l'origine, l'**usure** sur 4 et la date de chaque cran) pour **s'y téléporter**, l'**user d'un cran** (comme après une cérémonie ; `/xsmp rituel user <n°>`), **restaurer** une ruine (elle redevient l'autel intact, et l'autel intact actuel est supprimé) ou **supprimer** un autel (le terrain d'origine revient, blocs et biome, pour les autels bâtis depuis la 1.7.5), **faire tomber un nouvel autel** (brise l'intact et lance la météorite), bâtir l'autel intact là où tu es, distances min/max de la chute, sanctuaire doré on/off, **donner un compas** à un joueur (sans rituel), recevoir le livre.
- **Réglages** (menu *Réglages* ou `claims.ritual.*`) : offrande (étoile, cœur de la mer, netherite...), crédits de l'Étoile, paliers (`claims.ritual.tiers`, liste `MATIÈRE:quantité`), crédits par palier, gardiens de l'autel, délai du Passage du Compas, nuit seulement, membres présents, annonce, éclair, boussoles, livre, nouveaux autels (`claims.ritual.altars` : `min-distance` 1000, `max-distance` 1500, `biomes` recherchés, `sanctuary`) ; coût d'un chunk, 64 chunks max par territoire (`claims.max-chunks`), territoire d'un seul bloc (`claims.adjacent`), mondes autorisés (`claims.worlds`, vide = tous sauf la salle d'attente). La suppression d'une faction libère son territoire (étoiles en attente rendues). Données dans `plugins/XSMP/claims.yml`, `ritual.yml` et `autels/` (terrain d'origine de chaque autel).

### Factions et quêtes communes (`/f`)
L'onglet **Faction** du menu (`/f`, `/faction`, `/quetes`) : la vie de la faction, sans rien changer aux territoires. Un joueur sans faction a la même chose pour lui seul (tout le suit s'il en rejoint une).
- **Six quêtes communes par semaine**, une de chaque sorte (Livraison, Minage, Récolte, Chasse, Aventure, Métiers), les mêmes pour tout le serveur, renouvelées le lundi à minuit. Tous les membres avancent ensemble, et la quantité dépend du nombre de joueurs actifs. Les livraisons se font depuis le menu. Les blocs posés à la main et les mobs de générateurs ne comptent pas.
- **Récompenses** : 100 XP de faction par quête, 200 de plus si les six sont faites, et 40 XCoins pour chacun de ceux qui ont vraiment aidé (au moins 8 % de la quête). Un rituel réussi et les donjons rapportent aussi de l'XP.
- **Niveaux** (20 au plus) : chacun donne **un chunk à prendre** ; certains agrandissent le **coffre de faction** (jusqu'à 6 rangées) ; les niveaux 5, 10, 15 et 20 donnent des XCoins à tous les membres.
- **Coffre de faction** : `/f coffre`, partagé entre les membres. Si la faction est supprimée, son contenu est rendu aux membres.
- **Membres** (ce que chacun a apporté cette semaine) et **Classement** des factions. Admins : `/f xp <faction|joueur> <nombre>`. Données dans `plugins/XSMP/factions.yml`.

### Donjons (`/donjon`)
Des salles à vagues, seul ou jusqu'à 5, dans un monde à part. Depuis le SMP (`/donjon` ou l'onglet **Donjons**), ou depuis le **lobby** (onglet Jouer → **Donjons** : le joueur part au SMP, et on peut inviter tout le réseau).
- **Un écran de chargement** (noir, barre de 0 à 100 %) dès le départ : le donjon se crée pendant que le joueur arrive au SMP, et l'écran s'en va quand son jeu en a reçu l'entrée. Compter 3 à 4 secondes depuis le lobby. Les invités ont le même, et le chef ne peut pas lancer le combat tant que quelqu'un charge encore.
- **Trois lieux** modélisés en 3D, chacun avec ses créatures : la **Carrière d'Améthyste**, la **Crypte des Arpenteurs** et la **Fonderie Ardente**. Au bout : L'Arpenteur Spectral.
- **Plus on est nombreux, plus c'est dur** : par joueur en plus, 45 % de monstres, 12 % de vie pour chacun et 55 % pour le boss. Avec un équipement prêté, qui s'améliore à chaque salle, les monstres frappent aussi plus fort de salle en salle.
- **On choisit** : 5, 10 ou 15 manches, ou **sans fin** (un boss toutes les 5 manches, puis on s'arrête avec son butin ou on continue) ; Facile, Normal, Difficile ou Cauchemar. Chacun vient avec **son équipement** : ce qui s'y use est réparé à la sortie. Les classes prêtées (Chevalier, Rôdeur, Mage) sont coupées par défaut (`donjons.classes-pretees`).
- **Entre deux manches**, trois cartes : chacun prend un **bonus** pour le reste du donjon (vie, dégâts, foudre, sangsue...). Certaines créatures sont renforcées (blindée, rapide, explosive, vampire).
- **À terre au lieu de mourir** : un allié resté 3 s à côté relève le joueur. Tout le monde à terre : c'est perdu, mais **personne ne perd jamais ses affaires**. L'inventaire et la position d'avant sont sur le disque pendant le donjon : un plantage ou une déconnexion ne coûte rien (90 s pour revenir). Ce qu'on reçoit pendant un donjon joué avec un équipement prêté (butin, cadeau du jour, mise gagnée, XP d'une question...) attend à la sortie.
- **Le coffre de fin** : un butin différent pour chacun, meilleur si c'est long et difficile, des XCoins et de l'XP. Après 3 victoires dans la journée, il est réduit. Au plus 3 éclats d'éclipse par victoire ; la Faux n'y tombe qu'à partir de Difficile, et rarement (5 % au plus).
- Records par lieu et par difficulté. Réglages : `donjons` dans `config.yml` (4 donjons à la fois, 5 joueurs). Données : `donjons.yml` et `donjons/`.

### L'armure de Doom (`/doom`)
Une longue quête en cinq chapitres, racontée dans un journal (`/doom journal`).
1. **Le masque brisé** : la première victoire en donjon donne un **fragment de Doom**. Les coffres en cachent d'autres (à partir de Normal ; plus c'est dur et long, plus il y en a).
2. **Trois mondes** : dans chaque lieu, en Difficile ou en Cauchemar, trois **sceaux** sont cachés contre les murs. Les toucher tous avant le boss donne la **relique** du lieu.
3. **La forge** : les trois reliques ouvrent la **salle du trône** (`/doom trone`). Chaque pièce demande la même en netherite (ses enchantements restent) et des fragments : 8 pour le masque, 14 pour le plastron, 10 pour les jambières, 8 pour les bottes (**40 en tout**).
4. **L'épreuve** : armure complète sur soi, `/doom epreuve` ouvre la **Citadelle de Doom** (10 manches en Cauchemar, amis bienvenus).
5. **Doom** : l'armure s'éveille.

- **Incomplète ou endormie, elle ne fait que protéger**, comme la netherite. **Éveillée et portée en entier**, elle protège plus, ne s'use plus, et donne ses pouvoirs :
  - **voler** : saut en l'air pour planer, saut maintenu pour foncer (44 blocs par seconde, un tiers plus vite qu'une fusée d'élytres) ; pas de dégâts de chute ni de noyade ;
  - **arrêt sur place** : accroupi en plein vol, pour rester immobile dans le ciel (construire, viser, regarder) ; un saut et il repart ;
  - **piqué** : accroupi + saut en vol, il fonce vers le sol et l'impact frappe les monstres à 5 blocs autour ;
  - **éclair** : main vide + <kbd>F</kbd> (24 blocs, saute sur deux autres cibles) ;
  - **bouclier** : accroupi + <kbd>F</kbd> ;
  - **grand bond** : accroupi + saut, au sol ; et des poings aussi forts qu'une épée.

  Une réserve d'énergie limite tout ça. **Au sol**, elle se remplit seule (17 s). **En l'air**, non : l'armure brûle alors le **charbon** de l'inventaire (un charbon = 5 s de propulsion, un bloc = 9 charbons ; `doom.energie-par-charbon`). Sans charbon, une réserve pleine donne 25 s de propulsion, puis il ne reste qu'à planer. Rien de tout ça en vol pendant un combat contre un joueur (`doom.vol-en-combat`). L'éclair et l'impact touchent les joueurs (`doom.pvp`), 3 cœurs au plus.
- Portée par quelqu'un qui n'a pas passé l'épreuve, elle se rendort. Fragments plus ou moins fréquents : `doom.chance-fragments`. Essais : `/doom admin`. Données : `doom.yml`.

### Musée des premières découvertes (`/musee`)
Une salle à visiter, avec 22 vitrines : œuf de dragon, élytres, trident, masse, totem, Faux du Méridien, masque de Doom... Le **premier joueur du serveur** qui a l'objet en main y laisse son nom et la date ; tant que personne ne l'a trouvé, on n'en voit que l'ombre. Données dans `musee.yml`.

### Émotes (`/emote`)
`/emote` ouvre le choix, `/emote danser` la joue tout de suite : **S'asseoir**, **Saluer**, **Applaudir**, **Danser**, **Robot**, **Cosaque**. Un clic droit main vide sur un escalier fait aussi s'asseoir. Les autres voient le vrai skin du joueur bouger ; lui se voit de face (assis, il garde sa vue). Bouger, s'accroupir ou prendre un coup y met fin. Sur le SMP seulement.

### Carte web personnelle (`/carte`)
Chaque joueur a **sa propre carte** dans le navigateur, qui ne montre **que les chunks qu'il a chargés lui-même** (pas la carte du serveur : rien à espionner). Vue de dessus avec les couleurs des blocs, zoom et déplacement, sa position, Overworld / Nether / End.
- **Hébergée sur GitHub** (par défaut, `map.hosting: GITHUB`) : rien à ouvrir sur le panel, le serveur n'héberge rien. Toutes les 5 min (`map.github.interval`), le plugin envoie les cartes sur le dépôt public `Slipers/XSMP-cartes`, **chiffrées** (AES-GCM) avec une clé tirée du lien de chaque joueur : la clé est après le `#` du lien, elle n'arrive jamais chez GitHub, donc personne d'autre ne peut lire une carte. La page est sur `slipers.github.io/XSMP-web/carte/`. Le dépôt ne garde qu'un seul commit, remplacé à chaque envoi (il ne grossit pas). La position du joueur est celle du dernier envoi (grisée s'il est hors ligne).
- **Mise en route** : crée un jeton GitHub *Fine-grained* limité au dépôt `XSMP-cartes`, permission **Contents : Read and write** (https://github.com/settings/personal-access-tokens/new), mets-le dans `map.github.token`, puis `map.enabled: true` et `/xsmp reload`. État, dernier envoi et bouton *Envoyer maintenant* : `/xsmp` → *Réglages* → *Carte web*.
- **Mode serveur** (`map.hosting: SERVEUR`) : l'ancien petit site du plugin, en direct, mais il faut un port en plus sur le panel (`map.port`, et `map.url` = l'adresse publique, ex. `http://ip-du-serveur:8100`).
- `/carte` (ou le bouton **Ma carte** de `/parametres`) donne un lien privé ; `/carte nouveau` en crée un autre et coupe l'ancien (si le lien a fuité).
- La carte se remplit à partir de l'activation : les zones visitées avant ne sont pas dessinées.

### Menus vanilla (façon Donut SMP)
Tous les menus (`/xsmp`, `/parametres`, `/profile`, `/homes`, `/claim`, le formulaire de candidature...) sont des **dialogues du jeu** et plus des coffres : titre, texte, boutons avec icônes sur deux colonnes, infos au survol, champs de texte, curseurs et cases à cocher. Rien à installer côté joueur (le pack de ressources n'est pas nécessaire pour les menus).

### Menu plein écran des joueurs (`/parametres`, `/ami`, `/profile`)
Les menus des joueurs s'affichent **en plein écran, dans le monde**, dans un style futuriste (panneaux sombres, néons, titres dessinés, cartes qui s'animent au survol) : une barre en haut avec les onglets (**Profil**, **Faction**, **Donjons**, **Amis**, **Inventaires**, **Noël** pendant la période, **Paramètres**), et une **flèche** qu'on bouge à la souris. Clic pour choisir, molette pour changer d'onglet, accroupi pour fermer. Pendant le menu, le jeu du joueur n'affiche ni viseur, ni main, ni barre d'XP (il s'y croit spectateur ; pour le serveur, rien ne change).
- À l'ouverture, la caméra **descend dans une grotte luxuriante** (faux blocs vus par le joueur seul, environ 5 000, retirés à la fermeture) où s'affiche le menu ; sans place dessous (près du fond du monde, au-dessus du vide), la grotte se fait autour de lui derrière un fondu au noir. L'animation se coupe dans Paramètres → Affichage → **Animation du menu** : le menu s'ouvre alors directement dans la grotte. Paramètres → Affichage → **Décor désert** remplace la grotte luxuriante par une grotte de grès, avec sable, cactus, buissons morts, lanternes et une petite oasis.
- La première fois, on règle la **taille du menu** pour qu'il remplisse l'écran ; la vitesse de la flèche se règle dans l'onglet Paramètres.
- Pour écrire un nom (profil) : un clic sur le champ, puis on tape dans le chat (<kbd>T</kbd>) et Entrée : le message ne part pas dans le chat, il arrive dans le champ.
- Pas d'évasion possible : le menu ne s'ouvre ni en l'air, ni dans l'eau ou la lave, ni sur une monture, ni dans les 5 s après un coup ; le moindre dégât le ferme (et le recul s'applique normalement).
- Pendant le menu, les barres du haut (vocabulaire, redémarrage, rituel, boss, raids) sont cachées, puis reviennent.
- S'il ne peut pas s'ouvrir (pas posé au sol...), l'ancien menu s'ouvre à la place ; `/parametres classique` l'ouvre aussi.

### Amis et messages privés (`/ami`, `/msg`)
- **Demandes d'ami** : `/ami ajouter <joueur>` (accepter / refuser en un clic dans le chat), `/ami retirer`, `/ami liste` ; ou tout depuis l'onglet **Amis** (`/ami` seul). 50 amis max, gardés dans `plugins/XSMP/amis.yml`.
- **Connexion d'un ami** : un petit message (et un son) visible par toi seul, coupable dans l'onglet Amis ; à ta connexion, la liste de tes amis en ligne et tes demandes en attente.
- **Messages privés** : `/msg <joueur> <message>` (`/tell`, `/w`, `/mp`), `/r` pour répondre, `/ignorer <joueur>` pour ne plus rien recevoir de quelqu'un (ni message, ni demande d'ami). Le son suit « Son des mentions ».
- **Pas de dégâts entre amis** (`/ami paix <ami>`, coupé par défaut) : épée, flèches et potions nocives ne touchent plus cet ami ; il est prévenu.
- **Amis sur la barre de localisation** (le repère au-dessus de la barre d'XP) : chaque ami en ligne dans le même monde y apparaît en rose, où qu'il soit, sauf s'il se cache (onglet Amis ou `/ami localisation interdire`). Quand la règle du jeu `locator_bar` est active, le jeu y montre déjà tous les joueurs : XSMP n'ajoute rien (pour ne voir que ses amis : `/gamerule locator_bar false`).
- **♥ dans la liste Tab** à côté de tes amis (vu par toi seul), tes amis sur ta **carte web** s'ils l'acceptent, et `/stats <ami>` même quand il est hors ligne.

### Paramètres des joueurs (`/parametres`)
Chaque joueur règle ce qu'il voit et entend, gardé dans `plugins/XSMP/parametres.yml` :
- **Chat** : son des mentions, messages de mort et d'AFK (et de connexion, si le serveur les annonce).
- **Notifications** : quiz de vocabulaire, sons de fermeture.
- **Affichage** : coordonnées + direction et heure du jeu en bas de l'écran (coupés par défaut), animation d'ouverture du menu plein écran (activée par défaut).
- **Confidentialité** : cacher sa dernière connexion (`/seen`) et son temps de jeu (`/stats`, `/playtime`, classement compris) aux autres joueurs (les admins voient toujours), et montrer ou non **ses cosmétiques**.

### Profils d'inventaire (`/profile`, admins et `xsmp.profile`)
Plusieurs inventaires pour la même personne : un pour jouer, un pour construire, un pour modérer...
- Un profil garde **inventaire, armure, main secondaire, coffre de l'Ender, XP, vie, faim, effets, mode de jeu et position**.
- `/profile` ouvre l'onglet **Inventaires** du menu plein écran : créer (vide ou copie de l'état actuel), utiliser, sauvegarder, renommer, changer l'icône (objet en main), supprimer. `/profile <nom>` change directement, `/profile sauver` sauvegarde.
- Changer de profil **sauvegarde d'abord** celui en cours, sur disque, avant de charger l'autre : rien n'est perdu (en cas d'erreur, rien ne change). Refusé pendant un donjon.
- **Téléportation** à la position du profil : réglable par joueur (par défaut `profiles.teleport`). Max 10 profils (`profiles.max`). Fichiers dans `plugins/XSMP/profils/`.

### Homes (`/home`, permission `xsmp.home`)
Des points de téléportation personnels. **Pour l'instant réservés à la permission `xsmp.home`** : ops par défaut, et les admins l'ont d'office (à donner via LuckPerms pour l'ouvrir à d'autres).
- `/sethome [nom]` pose un home là où tu es (sans nom : « home » ; un nom qui existe déjà le **déplace**). `/home [nom]` y téléporte (sans nom : direct avec un seul home, le menu sinon). `/delhome <nom>` le supprime.
- `/homes` ouvre le **menu vanilla** : y aller, poser un nouveau home (l'objet en main devient son icône), le déplacer là où tu es, le renommer, changer son icône, le supprimer.
- **Téléportation** après 3 s sans bouger ni prendre de dégâts (`homes.delay`, 0 = tout de suite) ; les admins partent tout de suite.
- **3 homes par joueur** (`homes.max`), sans limite pour les admins. Pas de home dans la salle d'attente, ni dans le **territoire d'une autre faction** (`homes.claims`, les admins peuvent).
- **Gestion admin** : `/xsmp` → *Joueurs* → **Homes** (ou le bouton *Homes des joueurs* de `/homes`) : réglages, et les homes de chaque joueur pour y aller, les déplacer, les renommer, les supprimer (un par un ou tous). `/homes <joueur>` ouvre directement ceux d'un joueur. Données dans `plugins/XSMP/homes.yml`.

### Performances & RAM
`/xsmp` → *Serveur* → *Performances & RAM* : RAM occupée, TPS, MSPT, chunks, entités, et ses leviers (section `performance` de `config.yml`) :
- **Vue réduite AFK** : un joueur AFK charge moins de chunks (4 par défaut), sans descendre sous la distance de simulation (les fermes AFK tournent). Sa vue revient dès qu'il bouge.
- **Vue réduite en vol** (`performance.flight-view`, activé) : avec une grande distance de vue, le serveur n'arrive pas à charger les chunks aussi vite qu'on avance en élytres. Dès qu'il manque des chunks devant un joueur qui va vite, sa vue passe à 12 chunks (réglable) et le serveur ne s'occupe que des chunks proches ; elle revient 6 s après qu'il a ralenti.
- **Vue selon la RAM** : si la RAM sature (85 % par défaut), la distance de vue des mondes baisse de 2 chunks, puis remonte quand ça va mieux (jamais sous 6).
- **Admins** (`xsmp.admin`) : aucune de ces trois réductions, leur vue reste toujours celle du monde d'origine.
- **Nettoyage du sol** : toutes les 10 minutes (réglable, avec un seuil d'objets facultatif), compte à rebours annoncé puis nettoyage des objets et orbes au sol (sauf les objets lâchés depuis moins d'une minute et les objets renommés). Bouton *Nettoyer maintenant*.
- **Salle d'attente** : le monde des candidatures est déchargé quand personne n'y est.
- **Pas de fermes pour les absents** (`performance.pause-empty-areas`, activé) : sans joueur autour, le jeu décharge déjà les chunks quelques secondes après une déconnexion. Les *chunk loaders* sont bloqués en plus : un objet, un mob ou un wagonnet ne passe plus un portail si aucun joueur n'est près du départ ou de l'arrivée (compteur des passages refusés dans le menu). Les chunks gardés par `/forceload` s'affichent et se libèrent d'un clic.
- **Mobs par chunk** (`/xsmp chunks`, `performance.chunk-limit.max`, 0 = pas de limite) : une fois la limite atteinte, plus aucun mob n'apparaît dans le chunk (apparitions naturelles, spawners, naissances, œufs, golems des villages...). **Le surplus déjà là disparaît aussi** (`remove-excess`, activé) : toutes les 10 s, un chunk au-dessus de la limite est repéré, les joueurs à moins de 64 blocs sont prévenus, puis après le délai de grâce (`grace-seconds`, 60 s) les mobs en trop sont retirés, les plus nombreux et les plus récents d'abord. Ne sont jamais retirés (mais comptent dans la limite) : les mobs nommés, apprivoisés, en laisse ou montés, les poissons et axolotls d'aquarium, les villageois avec qui on a commercé, les boss, les raids, les gardiens du rituel et les mobs qui portent un objet ramassé. Bouton *Retirer le surplus maintenant* (`/xsmp chunks nettoyer`) pour le faire sans attendre. Un joueur qui nourrit un animal pour l'élevage dans un chunk plein est prévenu et garde sa nourriture. Ne sont jamais bloqués : le rituel et les autres plugins, les commandes, les raids, les chambres des épreuves, les abeilles qui sortent de leur ruche, les mobs sortis d'un seau, les transformations, et les golems ou le wither construits par un joueur. Le menu liste les **chunks les plus peuplés** du serveur, avec le mob le plus nombreux ; un clic t'y emmène. Conseillé : 50 à 80.
- Pour pré-générer la carte, utilise **Chunky** (la pré-génération de XSMP a été retirée en 1.8.4). Les anciens **réglages optimisés** (`/xsmp optimiser`) ont été retirés en 1.8.3 : au premier démarrage, XSMP remet les valeurs d'origine de ceux qu'il avait appliqués (`server.properties` tout de suite, Paper et Spigot au redémarrage suivant), puis supprime `tuning.yml`.
- **TPS bas mais RAM libre ?** Plus de RAM n'aide pas : chaque tick du jeu est calculé sur un seul cœur. Ce qui le ralentit, ce sont les mobs entassés et le nombre de chunks simulés.
- Le panel affiche la RAM **réservée** par Java (`-Xmx`), pas celle utilisée : le chiffre baisse peu. Paper 26 n'a plus de « spawn chunks » toujours chargés, rien à régler de ce côté. Conseils dans le menu (Xmx, flags d'Aikar, distances de vue, pré-génération).

### Commandes pour les joueurs
Chaque commande marche en raccourci (`/coords`) **et** via `/xsmp` (`/xsmp coords`). Les doublons `/xsmp:…` sont masqués de l'autocomplétion. Chaque commande peut être **désactivée** dans le GUI (`/xsmp` → *Joueurs* → *Commandes*). Elle ne marche alors plus pour personne et disparaît de l'autocomplétion.

| Commande | Description |
|---|---|
| `/coords [joueur]` | Partage ta position dans le chat (ou en privé). Clic pour copier, conversion Nether ↔ Overworld au survol. |
| `/playtime [joueur\|top]` | Temps de jeu (statistique vanilla) et classement. |
| `/stats [joueur]` | Survie d'un joueur **en ligne** (ou d'un ami, même hors ligne) : jour sur le SMP, temps de jeu, morts et place au classement, joueurs et monstres tués, blocs minés, distance. Sans pseudo : les tiennes, avec les noms des autres joueurs à cliquer. Les diamants minés ne sont visibles que par soi-même et les admins, le temps de jeu suit `/parametres`, et un joueur en vanish est « pas en ligne ». |
| `/noel` | Compte à rebours de Noël et du Nouvel An, et état de ton cadeau du jour (pendant la période de Noël). |
| `/seen <joueur>` | Dernière connexion d'un joueur. |
| `/afk` | Passe en AFK. Il y a aussi une détection automatique après 5 min : tag `[AFK]` dans la tab list, et les joueurs AFK **ne bloquent pas la nuit**. |
| `/mort [top]` | Coordonnées de ta dernière mort, distance et direction (tu les reçois aussi en privé à chaque mort). `/mort top` : classement des morts. |
| `/emojis` | Liste des emojis, clic pour les insérer. |
| `/annonce <message>` | Annonce à tout le serveur (permission `xsmp.announce`, ops par défaut). |
| `/vanish [joueur\|list]` (`/v`) | Devient invisible pour les joueurs : disparaît de la tab list, du compteur de joueurs et de Discord, avec un faux message de déconnexion / connexion ; les monstres l'ignorent. Les admins (`xsmp.vanish.see`) le voient toujours. Gardé à la déconnexion (permission `xsmp.vanish`, ops par défaut). |
| `/restartwhen` | Heure du prochain redémarrage du serveur (celui de la nuit, ou un redémarrage déjà lancé). |
| `/inv [joueur] [ender]` (`/invsee`) | L'inventaire **complet** d'un joueur connecté, en direct : armure, main gauche, sac, barre, objet au curseur, grille de craft, ou son coffre de l'Ender. On prend et on pose les objets comme dans un coffre. Boutons : **copier sur moi** (clic gauche : remplace le mien, gardé de côté ; clic droit : ajoute aux miens), **reprendre le mien**, se téléporter, **vider** et **rendre** (2 clics). Touche <kbd>F</kbd> sur un objet : copie juste celui-là. Sans nom : liste des joueurs. Lecture seule sans `xsmp.invsee.edit`, pas de copie sans `xsmp.invsee.copy` (permission `xsmp.invsee`, ops par défaut). |
| `/inv <joueur> copier\|vider\|rendre [ender]` | Les mêmes actions sans ouvrir l'écran. `/inv rendre` : remet ton inventaire d'avant la copie. Les 10 derniers inventaires mis de côté sont gardés par joueur, même après un redémarrage (`plugins/XSMP/inventaires.yml`). |
| `/disguise <mob\|joueur>` (`/deguisement`) | Se **déguiser** en n'importe quel mob du jeu, gentil ou non, sauf les deux boss (tu es caché aux autres, un mob sans IA te suit et frappe avec toi ; les coups qu'il reçoit sont pour toi ; tu reçois son équipement ; tes cosmétiques sont posés sur lui). Tu te vois en mob en troisième personne : dans ta vue à toi, un grand mob est rapetissé pour ne pas te boucher la vue, et il s'efface quand tu regardes tes pieds. Ou se déguiser en **joueur** (son skin, son pseudo au-dessus de la tête, dans le Tab et le chat, son rang, et une copie de son stuff s'il est déjà venu). `/disguise off` : redevenir toi, avec ton inventaire d'avant (gardé dans `plugins/XSMP/deguisements.yml`, rendu même après un crash). Mourir déguisé ne fait rien tomber. Refusé pendant un donjon, et il faut l'enlever pour y entrer. Permission `xsmp.disguise` (ops par défaut). |
| `/setspawnpoint` (`/setspawn`) | Pose le **spawn du serveur** là où tu te tiens, dans le monde principal, regard compris : c'est là qu'arrivent les nouveaux joueurs et que réapparaissent ceux qui n'ont ni lit ni ancre. Permission `xsmp.setspawn` (admins). |
| `/kb <0-255>` (`/knockback`, `/recul`) | Met **Recul** à ce niveau sur l'objet tenu (main vide : donne un bâton) ; `/kb 0` l'enlève. La victime est projetée aussi loin que le terrain chargé le permet (environ 170 blocs avec une distance de vue de 10) et de plus en plus haut selon le niveau, sans dégâts de chute à l'atterrissage. Dans les mains de quelqu'un sans la permission, l'arme redevient Recul II. Permission `xsmp.knockback` (ops par défaut). |
| `/sus <joueur> [durée]` | **Test de suspicion de triche** : observe le joueur sans le prévenir (60 s par défaut, de 10 s à 10 min, `/sus stop <joueur>` pour arrêter) puis fait un rapport : vitesse, vol / flottement, portée et angle des coups, clics par seconde, vitesse de minage, blocs cassés de trop loin, filons cachés (x-ray) et score TopLuck, avec un verdict. Ce sont des indices (le lag peut fausser), pas une preuve. Permission `xsmp.sus` (ops par défaut). |
| `/parametres` (`/settings`, `/options`) | Menu plein écran du joueur : profil, amis, inventaires, paramètres (chat, notifications, affichage, confidentialité). |
| `/ami [ajouter\|accepter\|refuser\|retirer\|liste\|paix\|localisation] [joueur]` (`/amis`, `/friend`) | Tes amis : sans argument, l'onglet Amis du menu. |
| `/duel [joueur\|file\|accepter\|refuser\|regarder\|revanche\|stats\|kit\|reglage] ...` (`/defi`, `/1v1`) | Duels au lobby (voir *Duels*). Depuis le SMP : `/duel enjeu <joueur> [1\|3\|5]` pour un duel avec mise, `/duel recuperer` pour récupérer un gain. Au lobby : `/duel <joueur> smp <1\|3\|5> [mise]` avec son stuff du SMP, `/duel bot [difficulté] [kit] [1\|3\|5] [map]` contre un bot. |
| `/minijeux [rejoindre\|inviter\|quitter] [joueur]` (`/minijeu`, `/mj`) | Mini-jeux au lobby : Spleef, TNT Run, parkour, course en élytres (voir *Mini-jeux*). Depuis le SMP, la commande y emmène. |
| `/donjon [inviter\|rejoindre\|quitter] [joueur]` (`/donjons`, `/dungeon`) | Les donjons du SMP : le menu, inviter quelqu'un, le rejoindre, sortir. |
| `/doom [journal\|trone\|epreuve]` | L'armure de Doom : où tu en es, le journal, la salle du trône, l'épreuve. |
| `/f [quetes\|membres\|niveaux\|classement\|coffre]` (`/faction`, `/quetes`) | Ta faction : quêtes communes, membres, niveaux, classement, coffre partagé. |
| `/musee` | Visiter le musée des premières découvertes. |
| `/emote [asseoir\|saluer\|applaudir\|danser\|robot\|cosaque]` (`/assis`, `/danse`, `/saluer`) | Une émote ; sans nom, le menu pour choisir. |
| `/msg <joueur> <message>` (`/tell`, `/w`, `/mp`), `/r <message>` | Messages privés ; `/r` répond au dernier. |
| `/ignorer [joueur]` (`/ignore`) | Ne plus recevoir les messages privés ni les demandes d'ami d'un joueur (sans nom : la liste). |
| `/profile [nom\|sauver\|liste]` (`/profil`) | Profils d'inventaire (admins et permission `xsmp.profile`). |
| `/carte [nouveau]` (`/map`) | Lien vers ta carte web personnelle (seulement ce que tu as exploré). |
| `/claim [selection\|suivi\|discussion\|livre\|bords]` (`/territoire`) | Ton territoire (faction ou perso) : crédits, suivi de ta demande (avancement, discussion avec les admins), sélection au Compas du Géomètre, distance et direction de l'autel intact, les paliers du rituel, le Passage du Compas, le livre du rituel, les bords du chunk. |
| `/claim autoriser\|retirer <joueur>`, `/claim autorises` | Les joueurs hors de ton territoire qui peuvent y **casser et poser des blocs**. |
| `/reglement` (`/regles`, `/rules`) | Relire le règlement du serveur ; l'accepter tout de suite s'il a changé. |
| `/home [nom]` (`/maison`) | Va à un de tes homes (sans nom : direct avec un seul home, le menu sinon). Permission `xsmp.home` (ops par défaut). |
| `/homes` | Menu de tes homes : y aller, en poser, déplacer, renommer, supprimer. Admins : `/homes <joueur>` pour gérer ceux d'un joueur. |
| `/sethome [nom]` | Pose un home là où tu es (ou déplace celui qui porte ce nom). |
| `/delhome <nom>` | Supprime un de tes homes. |
| `/vocab [top]` (`/quiz`) | Jeu de vocabulaire : question en cours ou temps avant la prochaine, tes victoires ; `/vocab top` : classement. Admins : `/vocab menu`, `/vocab start` (question maintenant), `/vocab stop` (annuler). |

`/xsmp` sans argument affiche aux joueurs la liste de leurs commandes.

## Commandes admin (`xsmp.admin`, ops par défaut)

| Commande | Description |
|---|---|
| `/xsmp` (ou `/xmp`) | Ouvre le panneau d'administration (menu vanilla) : 6 catégories (Serveur, Candidatures & factions, Joueurs, Monde, Mini-jeux, Réglages) avec leurs infos au survol, le ramassage des objets et les profils d'inventaire |
| `/xsmp profile` | Profils d'inventaire (comme `/profile`) |
| `/xsmp status` | État du serveur, prochaine fermeture/réouverture |
| `/xsmp auto` / `open` / `close` | Change le mode d'accès |
| `/xsmp whitelist add <pseudo...>` | Ajoute un ou plusieurs joueurs |
| `/xsmp whitelist remove <pseudo>` | Retire un joueur |
| `/xsmp whitelist list` | Liste la whitelist |
| `/xsmp restart <temps>` | Redémarre dans `10s`, `5m`, `1h30`… |
| `/xsmp restart cancel` | Annule le redémarrage |
| `/xsmp reload` | Recharge la config et télécharge la dernière version |
| `/xsmp version` | Vérifie la version sans rien télécharger |
| `/xsmp rangs setup` | Crée les groupes LuckPerms `admin`, `matheux` et `modo` (à faire une fois) |
| `/xsmp rangs migrer` | Passe des anciens rangs (majorant, maire, mvp) aux nouveaux, avec confirmation |
| `/xsmp rangs` | Liste les rangs et les joueurs connectés |
| `/xsmp rang <joueur> <admin\|matheux\|modo\|prepa>` | Donne un rang (via LuckPerms) |
| `/xsmp morts` | GUI des compteurs de morts / Minorant |
| `/xsmp morts set <joueur> <nombre>` | Change le nombre de morts d'un joueur |
| `/xsmp morts reset [joueur]` | Remet à zéro un joueur ou tout le monde |
| `/xsmp commandes` | GUI pour activer / désactiver les commandes joueurs |
| `/xsmp pack` | État du pack de ressources (et te le renvoie) |
| `/xsmp topluck [joueur]` | Classement TopLuck (GUI), ou détail d'un joueur dans le chat |
| `/xsmp coffres` | Coffres de mort : réglages et coffres en attente (GUI, ou liste dans la console) |
| `/xsmp mobs` | Réglage des mobs passifs / agressifs (GUI, ou état dans la console) |
| `/xsmp mobs <passifs\|agressifs> <%>` | Ex : `150`, `50%`, `+10`, `-20`, `reset` (`/xsmp mobs reset` remet tout à 100 %) |
| `/xsmp mobs xp <%>` | XP de l'élevage en % du normal (300 % par défaut) |
| `/xsmp arenes verifier` | Au lobby : compare chaque arène construite à son plan, bloc par bloc, sur toute la hauteur du monde (terrain naturel, restes d'une ancienne version, blocs perdus). Les arènes libres sont réparées tout de suite, celles en plein duel sont signalées |
| `/xsmp chunks [limite <n>\|nettoyer]` | Limite de mobs par chunk (0 = pas de limite), retrait immédiat du surplus, chunks les plus peuplés (GUI, ou liste dans la console) |
| `/xsmp vacances [date\|stop]` | Mode *Vacances de Noël* : ouvert sans interruption jusqu'à la date (4 janvier 0 h par défaut), puis planning |
| `/xsmp candidatures` | Candidatures (GUI). Aussi : `liste`, `voir <#numéro\|joueur>`, `accepter <joueur> [faction]`, `refuser <joueur> [motif]`, `discussion <joueur>` (fil de messages), `message <joueur> <texte>` (écrire au candidat), `activer` / `desactiver` (marche aussi depuis la console du panel) |
| `/xsmp pickup [on\|off]` | Ramasser ou non les objets au sol, rien que pour toi (sans argument : inverse). Pratique pour inspecter un coffre de mort ou une base sans rien prendre. Gardé après déconnexion, aussi dans le panneau `/xsmp` |
| `/xsmp web [code]` | Éditeur web du formulaire et des réglages des candidatures : sans argument, donne le lien ; avec le code donné par le site, affiche le récap à appliquer |
| `/xsmp claims` | Territoires (GUI) : demandes, autel, crédits, chunks, réglages. Aussi : `demandes`, `voir <id>`, `discussion <id>`, `montrer <id>` (contours en particules), `credits <faction\|joueur> <n\|+n\|-n>` |
| `/xsmp xcoins <joueur> [n\|+n\|-n]` | XCoins d'un joueur : sans nombre, son solde ; sinon le change (au SMP, la demande part au lobby, qui tient les comptes) |
| `/xsmp rituel` | Autels du rituel (GUI) : `placer` (autel intact là où tu es), `autels` (liste), `tp [n°]`, `nouveau [confirmer]` (fait tomber un nouvel autel), `restaurer <n°> [confirmer]`, `user [n°] confirmer` (l'autel s'use d'un cran), `supprimer [n°] confirmer`, `compas <joueur>`, `livre [joueur]` |

**Permissions :** `xsmp.admin` (op), `xsmp.announce` (op), `xsmp.vanish` / `xsmp.vanish.see` (op), `xsmp.invsee` / `xsmp.invsee.edit` / `xsmp.invsee.copy` (op), `xsmp.knockback` (op), `xsmp.sus` (op), `xsmp.profile` (op), `xsmp.home` (op), `xsmp.bypass` (accès serveur fermé, à donner via LuckPerms), `xsmp.rank.admin` (op) / `xsmp.rank.matheux` / `xsmp.rank.modo` (données par les groupes LuckPerms), `xsmp.chat.emoji`, `xsmp.coords`, `xsmp.playtime`, `xsmp.stats`, `xsmp.seen`, `xsmp.afk`, `xsmp.death`, `xsmp.emojis`, `xsmp.restartwhen`, `xsmp.settings`, `xsmp.map`, `xsmp.claim`, `xsmp.rules` (tout le monde).

## Installation

1. Télécharge `XSMP.jar` depuis la dernière [release](https://github.com/Slipers/XSMP/releases) et mets-le dans `plugins/`.
2. Démarre le serveur une fois, puis ouvre `plugins/XSMP/config.yml`.
3. **Mises à jour automatiques** : rien à faire, le dépôt est public (plus besoin de token GitHub ; `updater.token` reste vide, un ancien token peut être retiré).
4. Sur ton panel, active le **redémarrage automatique** quand le serveur s'arrête, pour que `/xsmp restart` relance bien le serveur. Si tu lances le serveur avec un script en boucle, mets plutôt `restart.method: SCRIPT`.
5. **Discord** (facultatif) : crée un webhook dans les paramètres de ton salon (*Intégrations* → *Webhooks*), puis colle son lien dans `/xsmp` → *Réglages* → *Discord*.
6. **Rangs** : installe [LuckPerms](https://luckperms.net), puis tape `/xsmp rangs setup` une fois (ou `/xsmp rangs migrer` si tu avais les anciens rangs) et `/xsmp rang <pseudo> matheux` (ou `admin`, `modo`).
7. En jeu : `/xsmp` pour régler les horaires, la whitelist, les rappels, les commandes et les morts.

Tous les textes (messages, kick, MOTD) se modifient dans `config.yml` au format [MiniMessage](https://docs.papermc.io/adventure/minimessage/format). Les horaires, la whitelist et les rappels sont stockés dans `plugins/XSMP/data.yml`.

## Réseau : proxy Velocity + lobby + SMP

Le **même `XSMP.jar`** va sur les trois serveurs : il voit tout seul s'il tourne sur le proxy (Velocity) ou sur un serveur Paper.

- **Lobby** : tout le monde arrive ici, dans le menu plein écran (décor tiré au sort à chaque connexion : grotte luxuriante, Nether, End, Deep Dark, désert, grotte de glace, jardin de cerisiers ou temple sous-marin). Onglets *Jouer* (état du SMP, joueurs, amis dessus, bouton **Rejoindre**), *Amis*, *Réglages*. Le menu ne se ferme pas au lobby. Pas de chat ni de tab partagés avec le SMP.
- **SMP fermé ou qui redémarre** : les joueurs partent au lobby au lieu d'être déconnectés, et **reviennent tout seuls** à la réouverture. Un kick du SMP renvoie aussi au lobby.
- **Amis sur tout le réseau** : une seule liste d'amis (gardée par le proxy) ; on voit sur quel serveur est un ami, on peut le rejoindre, lui écrire (`/msg`, `/r`) et lui envoyer des demandes d'un serveur à l'autre.
- **Candidatures au lobby** : si le SMP est sur candidature, le bouton du SMP devient **Candidater** et le formulaire s'ouvre au lobby. Les dossiers restent sur le SMP (c'est là que les admins les traitent, comme avant) : le lobby reçoit tout seul le formulaire du SMP et lui envoie les candidatures. Le joueur est prévenu au lobby quand un admin décide ; une fois accepté, **Rejoindre** le fait entrer. Candidature en attente : **Suivre ma candidature** ouvre le suivi et la discussion avec l'équipe (salle d'attente du SMP, bouton *Retourner au lobby*). Un joueur pas encore accepté qui arrive au SMP est renvoyé au lobby au lieu d'être déconnecté. Le formulaire se règle **sur le SMP** (`/xsmp` → *Candidatures & factions*), pas au lobby.
- **Duels** (au lobby), avec les kits du lobby ou **avec son stuff du SMP** (carte **SMP**, avec ou sans mise), et **duels à enjeu** lancés depuis le SMP : voir plus bas.
- `/lobby` (`/hub`) et `/serveur` (`/smp`) pour changer de serveur.
- La liste des serveurs du jeu affiche le MOTD et le logo du SMP.
- LiteBans reste **seulement sur le SMP** : un joueur banni peut encore aller au lobby.

### Installation pas à pas (même hébergeur, même compte)

1. **Crée les 3 serveurs** sur ton panel : *Velocity* (proxy, **1 Go** suffit, 2 Go c'est large), *Paper 26.4.1* pour le lobby (4 Go), ton SMP actuel (10 Go). Il faut **Java 25** sur les trois, proxy compris. Sur Pterodactyl, importe l'egg [`pterodactyl/egg-velocity-xsmp.json`](pterodactyl/egg-velocity-xsmp.json) pour le proxy (Java 25, clé de forwarding aléatoire), voir [GUIDE-RESEAU.md](GUIDE-RESEAU.md).
2. **Mets `XSMP.jar`** dans `plugins/` des trois serveurs. Sur le lobby, n'ajoute rien d'autre (pas de LiteBans, pas de LuckPerms obligatoire).
3. **Premier démarrage du lobby** : XSMP demande dans la console « lobby ou survie ? ». Tape `xsmp mode lobby` (ou connecte-toi en op : une fenêtre te le demande). En mode lobby, XSMP coupe la whitelist de Minecraft (`white-list=false`) : tout le monde doit pouvoir entrer au lobby. Ton SMP actuel, lui, est reconnu tout seul (`survie`) puisqu'il a déjà ses données.
4. **Proxy** : démarre-le une fois. XSMP passe `player-info-forwarding-mode` en `"modern"` dans `velocity.toml` s'il le faut. Ouvre `velocity.toml` et déclare tes serveurs (adresses internes données par le panel) :

   ```toml
   [servers]
   lobby = "127.0.0.1:25566"
   smp = "127.0.0.1:25567"
   try = ["lobby"]
   ```

   Les noms comptent peu : XSMP apprend tout seul lequel est le lobby. Redémarre le proxy.
5. **La clé** : la console du proxy affiche `xsmp proxy <clé>`. Tape cette ligne **dans la console du lobby ET du SMP**, puis redémarre-les. XSMP règle `config/paper-global.yml` (Velocity activé + clé) et `online-mode=false` dans `server.properties`. Les comptes restent vérifiés par le proxy.
6. **Adresse des joueurs** : donne-leur l'adresse (et le port) **du proxy**. Le lobby et le SMP ne doivent plus être joignables en direct : la clé l'empêche déjà, mais si ton panel le permet, ne publie pas leurs ports.
7. Vérifie en te connectant au proxy : chaque serveur **se présente au proxy à la première connexion d'un joueur** (console du proxy : `le serveur « ... » s'est présenté`, puis `réseau complet` une fois le lobby et le SMP reconnus ; sur chaque serveur : `Réseau : connecté au proxy`). Avant la toute première connexion, `0 serveur(s) connu(s)` est normal.

8. **Duels** : rien à installer, ils tournent sur le lobby. Au premier démarrage, le lobby crée ses mondes d'arènes (`xsmp_arenes*`) : avec Paper 26 ils sont rangés dans `world/dimensions/minecraft/` du lobby, et XSMP les **efface et les reconstruit à chaque démarrage** (inutile de les sauvegarder). Après une mise à jour à chaud aussi, les arènes sont refaites dans un monde neuf et vide. Même principe pour les décors du lobby (`xsmp_lobby*_2`) ; leurs anciens dossiers sans numéro ne servent plus. Choisis les arènes dans `config.yml` du lobby (`duels.arenes`, voir plus bas).
9. **Duels à enjeu** : réglés dans `config.yml` **du SMP** (`duels.enjeu`). Les objets misés y restent en sécurité jusqu'au résultat (`plugins/XSMP/enjeux.yml`).

**Mises à jour du proxy** : il télécharge seul chaque nouvelle version (toutes les 10 minutes) et l'installe à son prochain redémarrage ; `restart-when-empty=true` dans `plugins/xsmp/mise-a-jour.properties` le fait redémarrer tout seul quand personne n'est connecté (seulement si le panel le relance). Détails dans [GUIDE-RESEAU.md](GUIDE-RESEAU.md).

Revenir sans proxy : sur le lobby et le SMP, remets `online-mode=true` dans `server.properties` et `proxies.velocity.enabled: false` dans `config/paper-global.yml`.

## Cosmétiques et XCoins (lobby)

Onglet **Cosmétiques** du menu du lobby : à gauche, ton personnage en 3D qui tourne doucement ; à droite, les cosmétiques dans trois rayons (**Tenues**, **Compagnons** et **Traînées**), ton solde au-dessus. Un clic sur un cosmétique l'essaie sur le personnage, puis le bouton du bas l'achète, le met ou l'enlève. Un seul par emplacement (tête, compagnon, traînée).

Chacun choisit de montrer ou non ses cosmétiques : `/parametres` → Confidentialité → **Mes cosmétiques** (le même réglage au lobby et au SMP, gardé dans `cosmetiques.yml`). Déguisé en mob, on les porte sur la tête du mob.

| Cosmétique | Catégorie | Emplacement | Prix |
|---|---|---|---|
| Haut-de-forme | Tenues | tête | 300 |
| Auréole lumineuse | Tenues | tête | 500 |
| Lanterne-luciole | Compagnons | compagnon | 800 |
| Chouette | Compagnons | compagnon | 1 000 |
| Renard | Compagnons | compagnon | 1 200 |
| Mini-golem | Compagnons | compagnon | 1 500 |
| Dragonnet | Compagnons | compagnon | 2 500 |
| Mini-Arpenteur | Compagnons | compagnon | battre l'Arpenteur Spectral |
| Couronne royale | Tenues | tête | 900 |
| Pétales de cerisier | Traînées | traînée | 400 |
| Flocons de neige | Traînées | traînée | 400 |
| Étincelles | Traînées | traînée | 600 |
| Flammes d'âme | Traînées | traînée | 700 |

- **Vus par tout le monde**, au lobby, en duel et sur le SMP, et par le joueur lui-même (vue de derrière ou de face ; rien pendant les caméras des duels ni dans les menus). Le haut-de-forme et la couronne se voient à la place du casque (la protection du vrai casque reste ; en créatif aussi, sans que le chapeau devienne un vrai objet ni que le vrai casque se perde), avec une petite étincelle de temps en temps. L'auréole tourne en flottant au-dessus de la tête et la lanterne suit le joueur en se balançant. Une **traînée** laisse quelques particules derrière le joueur quand il avance. Rien ne se voit en spectateur, invisible, en vanish ni dans le menu du lobby.
- **Compagnons 3D** : animés, ils suivent le joueur partout (les uns trottent, les autres volent près de l'épaule), l'attendent, s'assoient quand il s'arrête. S'accroupir en les regardant les caresse. Le **Mini-Arpenteur** ne s'achète pas : il vient à la première victoire sur le vrai, au rituel ou au bout d'un donjon.
- **XCoins** : ils se gagnent en jouant, jamais en payant. 5 par tranche de 10 min de jeu actif (rien en AFK), 10 à la première connexion du jour (+5 par jour de série, 40 au plus), 15 par duel gagné et 3 par duel perdu (pas contre un bot), pareil pour un mini-jeu à plusieurs, 20 par défi du jour, 10 par progrès du SMP, 40 par quête de faction à laquelle on a vraiment aidé, et ceux des donjons et des niveaux de faction. Chaque gain s'affiche discrètement au-dessus de la barre d'objets.
- Les ailes de dragon et les épées croisées ont été retirées : ceux qui les avaient achetées sont remboursés (1 200 et 600 XCoins) au premier démarrage du lobby.
- Le lobby tient les comptes (`plugins/XSMP/cosmetiques.yml`) ; le SMP lui envoie ce qui s'y gagne et en reçoit ce que chacun porte. Modèles 3D et pièce XCoin dans le pack de ressources.

## Duels (lobby)

Onglet **Jouer** du menu du lobby → **Duels** → **Combat** : on choisit son **kit**, le nombre de **manches** (1, 3 ou 5), la **map**, puis **classé**, **non classé** ou **défier** un joueur. Aussi en commande : `/duel` (`/defi`, `/1v1`).

Chaque étape a sa page : les kits en cartes, les **photos des arènes**, puis le récapitulatif à gauche (un clic revient à une étape). En file d'attente, un **radar** tourne avec le temps d'attente. Avant le combat, un face-à-face montre les deux camps ; à la fin, l'écran de résultat donne le score, l'ELO gagné ou perdu sur une barre et les chiffres du duel. L'onglet **Classement** a un podium, au général ou par kit.

- **Kits** : Épée, Hache et bouclier, Arc, UHC, Netherite et potions, Crystal, Masse et vent, Sumo, Boxe, Stuff au hasard, Lance (ruée et bouclier), Soupe (un clic droit rend 3,5 cœurs), Toiles (toiles d'araignée, eau et perles), le **kit perso**, plus la carte **SMP** (son propre stuff du SMP, voir plus bas). Chacun peut **réorganiser la barre** d'un kit (`/duel kit <kit>`, puis `enregistrer` / `defaut` / `annuler`).
- **Kit perso** : chacun compose les siens dans le menu (carte *Kit perso*) : jusqu'à **5 kits nommés** (bouton du nom en haut de l'atelier : en changer, en créer, renommer, supprimer) ; le kit choisi sert aux défis et contre les bots. À gauche son inventaire, à droite le catalogue (armes, distance, armure, soins, potions, blocs) ; on règle les quantités et les enchantements, on déplace, on peut partir d'un kit existant. Tout est gardé au fur et à mesure (`persos` dans `duels.yml`). Dans un défi, **les deux joueurs se battent avec le kit de celui qui défie** ; pas de file d'attente ni d'ELO. Contre un bot, il a le même kit.
- **Map** : une map précise, **aléatoire**, ou au **vote**. Au vote, tous les joueurs du duel ont 12 s pour voter juste avant de commencer (dans le menu, où la tête de chacun se pose sur la map qu'il veut, ou `/duel vote <map>`) ; à égalité, tirage au sort parmi les premières. La liste défile (molette ou barre), et une **étoile** sur chaque map la met en **favori** : elle passe en tête de liste. En file d'attente : vote si l'un des joueurs l'a demandé, sinon une des maps choisies.
- **Training** (à droite de **Duels**) → **Combat** : un duel contre un **bot**. Quand personne n'est en ligne, la page de défi y mène aussi. On choisit le kit, les manches, la map et la difficulté, ou avec `/duel bot [facile|moyen|difficile|expert] [kit] [1|3|5] [map]`. Ils jouent tous les kits (sauf le stuff du SMP) avec les objets et les règles d'un joueur : la difficulté change leurs réflexes, leur visée, leurs critiques et leurs soins, jamais leur vie ni leurs dégâts. Ils n'utilisent ni la canne à pêche ni les seaux. Rien ne compte dans les stats ni dans l'ELO, et la revanche part tout de suite.
- **Défis de Training** : sous chaque kit, le plus fort bot que tu as battu avec ce kit (✔ sur les difficultés déjà battues). Battre le bot **expert** dans tous les kits (sauf le kit perso) donne le tag **◎ Maître du Training** après le pseudo, au lobby (chat, liste Tab, au-dessus de la tête). `/duel stats` montre où tu en es.
- **File d'attente** 1 contre 1 ou 2 contre 2, classée ou non (`/duel file <kit> [2v2] [non-classe]`, la même commande une 2e fois quitte la file). Les adversaires sont choisis par ELO ; l'écart accepté grandit avec l'attente. **À trois en 2 contre 2** depuis 15 s (`duels.bot-2v2-secondes`, 0 = jamais), un bot rejoint le joueur le plus fort contre les deux autres : son niveau suit votre ELO moyen, et rien ne compte (ni ELO, ni stats).
- **Tiers** par kit, comme des minerais : Charbon, Cuivre, Fer, Or, Lapis, Émeraude, Diamant, Netherite, chacun en divisions III → I (50 ELO par division). Tout le monde part de 1000 (Fer III), avec 5 parties de placement par kit. `/duel stats [joueur]`.
- **Défis** : `/duel <joueur> [kit] [manches] [map]`, `/duel accepter|refuser [joueur]`, `/duel annuler`. Qui peut te défier : `/duel reglage tous|amis|personne`. On peut défier **n'importe qui sur le réseau** : la liste montre aussi les joueurs du SMP (avec le nom de leur serveur). La demande arrive dans leur chat ; s'ils acceptent, ils sont amenés au lobby, puis ramenés sur le SMP après le duel. En plein combat sur le SMP, il faut attendre la fin pour accepter.
- **Le match** : compte à rebours de 5 s, puis un **écran de chargement** de 0 à 100 % (l'arène se construit, puis ses tronçons sont envoyés au jeu de chaque joueur : rien ne se charge sous ses yeux). Les joueurs **s'attendent** : le chargement se termine quand le PC le plus lent a tout reçu, et tout le monde voit la map en même temps. La caméra fait ensuite le **tour de l'arène** (6,5 s), plonge vers la trappe, puis chaque joueur monte sur un **ascenseur** jusqu'à son point de départ (la tête reste libre). Entre deux manches, les joueurs sont **relancés** en l'air vers leur point de départ pendant que l'arène se remet à neuf. Impossible de sortir de l'arène (bordure du monde).
- **Ralenti du coup final** : au moment même du dernier coup, les combattants sont figés, la caméra sort de leurs yeux et se place de côté, et l'on voit le coup se terminer au ralenti : le perdant est projeté, retombe lentement et s'écroule (environ 4 s), puis les feux d'artifice. Personne ne peut agir pendant ce temps. Seuls les joueurs du duel et ses spectateurs le voient : le reste du lobby n'est pas touché (`duels.ralenti`). Pas de ralenti sur un abandon ni en boxe.
- **Rétro 1.8** : un kit à part (classé) où les coups n'ont plus de temps de recharge, comme avant la 1.9 : épée, canne à pêche, arc, pommes d'or, et pas de bouclier.
- **Entraînement au combo** : dans Training, après le kit, la carte **Combo** lance une minute contre un mannequin qui ne se défend pas et ne perd pas de vie. Chaque coup enchaîné (moins d'1,5 s entre deux coups) fait monter le combo ; ton record est gardé.
- **Chiffres du duel** : à la fin, dégâts donnés et reçus, plus long combo (coups enchaînés sans être touché), coups critiques et précision à l'arc (écran de fin, détail au survol, et une ligne dans le chat).
- **Série de victoires** : à partir de 3 victoires d'affilée contre des joueurs, 🔥 et le nombre s'affichent après le pseudo au lobby. Aucun message.
- **Défis du jour** : trois défis par jour, les mêmes pour tout le monde, renouvelés à minuit (Duels → Classement → **Défis**). Gagner des duels dans un kit, jouer des duels, battre un bot, faire un combo, des critiques ou toucher des flèches. Un message (à toi seul) quand tu en réussis un.
- **Effets de victoire** : l'effet joué sur le perdant quand tu le mets à terre (Duels → Classement → **Effets**) : éclair, pluie de cœurs (5 victoires), fumée (10), explosion de plumes (20), âmes (35), étoiles (3 défis du jour réussis), notes de musique (10 défis). Au coup final, il part après le ralenti.
- **Cœurs au-dessus de la tête** : sur le lobby et le SMP, les points de vie de chaque joueur (et de chaque bot) s'affichent sous son pseudo, « 20 ❤ » (`duels.coeurs-au-dessus-de-la-tete`).
- **Après** : des **feux d'artifice** pour les gagnants, 7 s dans l'arène pour tout le monde, puis la caméra s'élève, passe au noir et descend jusqu'au menu du lobby (réglage *Animation du menu* coupé : le menu s'ouvre directement). Ensuite, écran de victoire ou de défaite avec le score, `/duel revanche`, `/duel rester` (rester regarder), retour au menu au bout de 15 s (`/duel retour` pour y aller tout de suite). Spectateurs : `/duel regarder <joueur>`.
- **Arènes** : `duels.arenes` dans `config.yml` du lobby, la liste des maps proposées. Par défaut : `plaine` (générée par le code), `dojo` (le ring au sumo, la cour avec les autres kits), `colisee` et `canyon` (tous les kits sauf le sumo), et `oasis` (arène de désert fermée, d'après la carte « AxePVP Arena » de NoobGamerz125 sur Modrinth, licence MIT : voir `src/main/resources/arenes/LICENCE-oasis.txt`). Les autres décors générés restent disponibles : `desert`, `mesa`, `aquatique`, `glace`, `champignons`, `nether`, `end`. Elles sont reconstruites à chaque démarrage. Au sumo, l'oasis donne une plateforme de style désert.
- **Maps en plus** : pose un fichier de maps (`.zip`) à côté de `XSMP.jar`, dans `plugins/` du lobby, **sans l'extraire**, puis redémarre. Il est reconnu tout seul (à son `xsmp-arenes.txt`), et ses maps apparaissent dans le menu, le vote et les commandes : rien à régler. Pour les enlever, retire le fichier. Les mises à jour du plugin n'y touchent pas. Chaque autre `.txt` du fichier est une arène, dont la première ligne donne les réglages (`#! cle=...;nom=...;icone=...;biome=...;heure=...;depart=...;largeur=...;longueur=...;decor=...;camera=...`).
- Chaque map a sa zone, à **4000 blocs** des autres ; deux exemplaires d'une même grande map sont à 480 blocs. Le lobby garde 2 arènes libres prêtes et oublie les plus anciennes pour économiser la mémoire.
- **Historique** : tes 10 derniers duels (adversaire, kit, map, score, ELO gagné ou perdu, avec un bot ou non) dans l'onglet **Classement** (bouton *Historique*) et dans `/duel stats`.
- Stats, historique, défis et kits réorganisés dans `plugins/XSMP/duels.yml` du lobby. Permission `xsmp.duel` (tout le monde).

### Duels à enjeu (stuff du SMP)

Depuis le SMP : `/duel enjeu <joueur> [1|3|5]` (`/duel mise`). L'autre accepte avec `/duel accepter`, puis une **fenêtre d'échange** s'ouvre chez les deux : chacun pose sa mise à gauche et voit celle de l'autre à droite. Toute modification annule les « Prêt ». Quand les deux sont prêts, 3 secondes, puis tout se verrouille :

- Les mises sont **mises de côté sur le SMP**, et les deux joueurs partent au lobby pour un duel avec **une copie de leur inventaire du SMP** (leur vrai stuff ne bouge pas, rien ne se perd dans l'arène).
- Le **gagnant remporte les deux mises** ; il les reçoit en revenant au SMP (ou avec `/duel recuperer` si son inventaire était plein).
- Match annulé (un joueur part ou n'arrive pas avant le début, arène en panne) : **chacun récupère sa mise**. Quitter **pendant** le combat compte comme une défaite. Sans résultat au bout de `duels.enjeu.remboursement-minutes` (60), les mises sont rendues.
- **Annonce** dans le chat du SMP (objets visibles en survolant) et sur **Discord** (événement *Duels à enjeu*, activé par défaut, se coupe dans `/xsmp` → *Réglages* → *Discord*).
- Pas de revanche automatique. Coupé avec `duels.enjeu.enabled: false` (config du SMP). Il faut le réseau (proxy + lobby).

### Duel avec son stuff du SMP, depuis le lobby (carte **SMP**)

Dans le menu des duels du lobby, la carte dorée **SMP** (à droite des kits) lance un duel avec **une copie de son inventaire du SMP** :

- **Défi seulement** : pas de file d'attente ni d'ELO. Après les manches, on choisit **Sans mise** (par défaut) ou **Avec mise**, puis le joueur à défier (au lobby ou sur le SMP). En commande : `/duel <joueur> smp <1|3|5> [mise]`.
- La carte est **grisée** pour qui n'a pas encore de stuff sur le SMP.
- **D'où vient la copie** : le SMP envoie au proxy l'inventaire de chaque joueur connecté (toutes les 2 secondes s'il a changé, et au moment où il part au lobby), plus, à chaque démarrage, celui des joueurs venus ces 120 derniers jours. Le proxy la garde (`plugins/xsmp/inventaires-smp.json` du proxy) : ça marche **même si personne n'est sur le SMP**, ou s'il est éteint. Après la mise à jour, il suffit que le SMP ait redémarré une fois avec un joueur connecté.
- À l'acceptation, le lobby demande au proxy la copie des deux inventaires. **Sans mise** : le duel part tout de suite, rien ne change de main.
- **Avec mise** : la fenêtre d'échange s'ouvre **au lobby**, sur la copie de son inventaire du SMP. Chacun pose sa mise et valide ; on se bat avec ce qui reste. Le SMP garde la trace de la mise (`plugins/XSMP/enjeux.yml`, section `a-retirer`) : les objets misés sont **retirés de l'inventaire du SMP** du joueur à sa prochaine venue, et le gagnant reçoit les deux mises **en revenant sur le SMP**. Match annulé : rien n'est retiré. Si le SMP est vide ou éteint, la mise et le résultat attendent au proxy et sont traités au prochain passage d'un joueur sur le SMP. Annonce dans le chat du SMP et sur Discord comme pour un duel à enjeu.
- Fenêtre fermée ou annulée avant la fin : rien ne bouge, retour au menu. Avec `duels.enjeu.enabled: false` (config du SMP), seul **Sans mise** reste possible.

## Mini-jeux (lobby)

Onglet **Jouer** → **Duels** → **Mini-jeux** (contre des joueurs) ou **Training** → **Mini-jeux** (contre des bots ou un fantôme). Aussi : `/minijeux`, même depuis le SMP.

| Mini-jeu | Principe | Maps |
|---|---|---|
| **Spleef** | Creuser le sol sous les autres à la pelle, ou leur lancer des boules de neige. Le dernier debout gagne. | Glacier, Volcan |
| **TNT Run** | Le sol disparaît sous les pas : ne jamais s'arrêter. Trois doubles sauts. | Temple, Station |
| **Parkour** | De point de passage en point de passage, contre la montre. | Îles célestes, Néon |
| **Élytres** | Traverser les anneaux à toute vitesse, avec trois fusées. | Canyon, Archipel |

- **À plusieurs** (2 à 8) : on ouvre une **salle** (publique, ou sur invitation), on choisit la map (ou au hasard) et, pour Spleef et TNT Run, 1, 3 ou 5 manches. Les amis s'invitent depuis la salle, même s'ils sont au SMP. Au bout d'un moment, les sols s'effritent par les bords pour que la partie finisse.
- **L'arrivée est filmée**, comme pour les duels : la caméra du menu recule, un **écran de chargement** va de 0 à 100 % (les joueurs **s'attendent** : tout le monde voit la map en même temps), puis la caméra survole la map et finit dans tes yeux, à ta place. Au Spleef et au TNT Run, elle tourne autour du plateau ; aux courses, elle remonte le parcours à reculons, à travers les anneaux. Environ 8 s, et 3 s seulement quand tous les joueurs connaissent déjà la map. À la fin, elle s'élève et redescend jusqu'au menu.
- **Training** : au Spleef et au TNT Run, des bots de quatre niveaux ; aux courses, un **fantôme** à battre : le sien (son record), ou celui d'une **médaille** (bronze, argent, or, diamant).
- **Records** par map, avec l'écart à chaque point de passage pendant la course. Une partie à plusieurs rapporte 15 XCoins au gagnant et 3 aux autres.
- Les maps sont dessinées par le plugin, dans leur propre monde (`xsmp_minijeux`), tranquillement au premier démarrage du lobby puis gardées. Rien à installer. Coupé avec `minijeux.enabled: false`. Données : `minijeux.yml` et `minijeux/` (les fantômes). Permission `xsmp.minijeux` (tout le monde).

## Fonctionnement de l'auto-update

1. Le plugin interroge l'API GitHub (`/releases/latest`), sans token puisque le dépôt est public.
2. Si la version de la release est plus récente, `XSMP.jar` est téléchargé et vérifié, puis placé dans `plugins/update/`.
3. Installation à chaud : XSMP vérifie le nouveau jar, se désactive (données enregistrées), puis Paper charge la nouvelle version à sa place. Le code qui fait l'échange est pris dans le **nouveau** jar, donc il peut lui-même être amélioré d'une version à l'autre. En cas d'échec, l'ancienne version est rechargée.
4. Si l'installation à chaud est désactivée ou reportée, Paper installe le jar au démarrage suivant.

> La première installation de la v1.3.0 (depuis la v1.2.0) demande encore un redémarrage : c'est la v1.3.0 qui apporte l'installation à chaud.

## Publier une nouvelle version

```powershell
.\scripts\release.ps1 1.0.1
```

Le script compile le plugin, publie le pack de ressources sur le repo public `Slipers/XSMP-pack` s'il a changé, met à jour la version, crée le tag `v1.0.1` et pousse le tout. GitHub Actions vérifie que le pack en ligne correspond, puis publie `XSMP.jar` dans une release. Sur le serveur, la nouvelle version s'installe toute seule dans les 10 minutes (ou tout de suite avec `/xsmp reload`), sans redémarrage.

Le site de l'éditeur web (dossier `web/`) se publie à part sur le repo public `Slipers/XSMP-web` (GitHub Pages) :

```powershell
.\scripts\publish-web.ps1 "message"
```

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

Le style des menus (panneaux, cartes, icônes, polices, affiches) vient d'un autre script, qui écrit aussi `src/main/resources/ui.json` :

```powershell
java -Dfile.encoding=UTF-8 tools/design/UiDesigner.java .
```
