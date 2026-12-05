# Éditeur web XSMP

Site de l'éditeur web du plugin **XSMP** (serveur Minecraft Paper) : on y écrit le formulaire de candidature et on règle les candidatures, avec un aperçu en direct de ce que voit le candidat.

**→ https://slipers.github.io/XSMP-web/** · [démo](https://slipers.github.io/XSMP-web/#demo)

## Comment ça marche

1. En jeu, un admin tape `/xsmp web`. Le plugin dépose le formulaire et les réglages sur [pastes.dev](https://pastes.dev) et donne un lien vers ce site.
2. Le site charge ces données, on modifie (questions, choix, règlement en livre, messages, réglages) avec l'aperçu du chat, du livre, du récapitulatif et des écrans.
3. « Enregistrer » dépose les modifications sur pastes.dev et donne une commande `/xsmp web <code>`. En jeu, le serveur affiche le récap des changements avec **[Appliquer]** / **[Annuler]**.

Le lien ne sert qu'une fois et expire (1 h par défaut). Seuls les questions et les réglages passent par pastes.dev : jamais de pseudo, de réponse de joueur ni de secret.

Site statique sans dépendance (HTML, CSS, JavaScript). Le code source vit dans le dépôt du plugin et est publié ici.
