package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Vocab;
import fr.slipers.xsmp.feature.VocabQuiz;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Réglages du jeu de vocabulaire : délai, nombre de mots, temps de réponse, récompense, choix et modification
 * des listes de mots (vocabulaire.yml).
 */
public final class VocabMenu extends Menu {

    private static final int[] LIST_SLOTS = {28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    public VocabMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<dark_gray>Jeu de vocabulaire";
    }

    private void save(String key, Object value) {
        plugin.getConfig().set(key, value);
        plugin.saveConfig();
    }

    private void toggle(int slot, Material icon, String name, String key, boolean value, List<String> lore, Runnable after) {
        List<String> full = new ArrayList<>(lore);
        full.add("");
        full.add(value ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ");
        full.add("<yellow>▸ Clic pour " + (value ? "désactiver" : "activer"));
        ItemStack item = Items.item(value ? icon : Material.GRAY_DYE, (value ? "<green><bold>" : "<red><bold>") + name, full);
        set(slot, value ? Items.glow(item) : item, click -> {
            save(key, !value);
            if (after != null) {
                after.run();
            }
            refresh();
        });
    }

    /** Réglage numérique : clic gauche +step, clic droit -step, Maj + clic pour écrire la valeur. */
    private void number(int slot, Material icon, String name, List<String> lore, String key, int value, int min, int max, int step,
                        String unit, Runnable after) {
        List<String> full = new ArrayList<>(lore);
        full.add("");
        full.add("<gray>Valeur : <white><bold>" + value + unit);
        full.add("<yellow>▸ Clic gauche : +" + step + " <dark_gray>• <yellow>Clic droit : -" + step);
        full.add("<yellow>▸ Maj + clic : écrire la valeur <dark_gray>(" + min + " à " + max + ")");
        ItemStack item = Items.amount(Items.item(icon, name, full), Math.max(1, Math.min(64, value)));
        set(slot, item, click -> {
            if (click.isShiftClick()) {
                plugin.prompts().ask(viewer, "<white>" + Text.plain(Text.mm(name)) + " : nouvelle valeur ? <gray>(" + min + " à " + max + ")", input -> {
                    try {
                        int v = Integer.parseInt(input.trim().replaceAll("[^0-9-]", ""));
                        if (v < min || v > max) {
                            throw new NumberFormatException();
                        }
                        save(key, v);
                        if (after != null) {
                            after.run();
                        }
                    } catch (NumberFormatException e) {
                        Text.send(viewer, "<prefix><red>Valeur invalide : <white>" + Text.escape(input) + "</white> (" + min + " à " + max + ").");
                    }
                    new VocabMenu(plugin, viewer).open();
                }, () -> new VocabMenu(plugin, viewer).open());
                return;
            }
            int next = Math.max(min, Math.min(max, value + (click.isRightClick() ? -step : step)));
            if (next == value) {
                playError();
                return;
            }
            save(key, next);
            if (after != null) {
                after.run();
            }
            refresh();
        });
    }

    @Override
    protected void build() {
        VocabQuiz quiz = plugin.vocab();
        String activeId = quiz.activeListId();
        int usable = quiz.prompts(activeId).size();
        int words = quiz.wordCount();

        // ── En-tête ──
        List<String> head = new ArrayList<>();
        head.add("<gray>Toutes les <white>" + quiz.intervalMinutes() + " min</white>, le chat donne <white>" + words + " mot" + (words > 1 ? "s" : ""));
        head.add("<gray>en français à traduire en anglais.");
        head.add("<gray>Le plus rapide gagne. Les réponses sont");
        head.add("<gray>cachées aux autres joueurs.");
        head.add("");
        head.add("<gray>Liste : <white>" + Text.escape(quiz.activeListName()) + "</white> <dark_gray>(" + usable + " mots à deviner)");
        head.add(!quiz.enabled() ? "<red>● Désactivé"
                : quiz.running() ? "<green>● Question en cours"
                : "<gray>Prochaine question : <white>dans " + Durations.formatLong(Math.max(1, quiz.secondsUntilNext())));
        String holder = quiz.tagHolderName();
        head.add("<gray>Tag Polyglotte : <white>" + (holder == null ? "personne" : Text.escape(holder)));
        head.add("");
        head.add("<dark_gray>Joueurs : /vocab, /vocab top");
        head.add("<dark_gray>Fichier : plugins/XSMP/" + VocabQuiz.FILE);
        set(4, Items.item(Material.WRITABLE_BOOK, "<#7fe7ff><bold>✎ Jeu de vocabulaire", head));

        // ── Déroulement ──
        toggle(10, Material.LIME_DYE, "Jeu activé", "vocab.enabled", quiz.enabled(),
                List.of("<gray>Pose une question toutes les", "<gray><white>" + quiz.intervalMinutes() + " minutes</white> dans le chat."), quiz::rescheduled);
        number(11, Material.CLOCK, "<yellow><bold>Délai entre les questions", List.of("<gray>Minutes entre la fin d'une question", "<gray>et la suivante."),
                "vocab.interval-minutes", quiz.intervalMinutes(), 1, 120, 1, " min", quiz::rescheduled);
        number(12, Material.PAPER, "<yellow><bold>Mots par question", List.of("<gray>Combien de mots français à", "<gray>traduire à chaque question."),
                "vocab.words", words, 1, 10, 1, "", null);
        number(13, Material.HOPPER, "<yellow><bold>Temps pour répondre", List.of("<gray>Ensuite, les réponses sont", "<gray>données dans le chat."),
                "vocab.answer-seconds", quiz.answerSeconds(), 15, 300, 5, " s", null);
        number(14, Material.PLAYER_HEAD, "<yellow><bold>Joueurs minimum", List.of("<gray>Pas de question s'il y a moins de", "<gray>joueurs actifs (pas AFK, pas en vanish)."),
                "vocab.min-players", quiz.minPlayers(), 1, 20, 1, "", null);
        number(15, Material.FEATHER, "<yellow><bold>Fautes de frappe tolérées", List.of("<gray>0 = orthographe exacte.", "<gray>1 : mots de 5 lettres et plus,",
                        "<gray>2 : mots de 8 lettres et plus.", "<dark_gray>Majuscules, accents et the/a/an/to", "<dark_gray>ne comptent jamais."),
                "vocab.typos", quiz.typos(), 0, 2, 1, "", null);
        number(16, Material.BOOKSHELF, "<yellow><bold>Longueur max des réponses", List.of("<gray>Les réponses de plus de X mots", "<gray>(les proverbes) ne sont jamais", "<gray>demandées. 0 = pas de limite."),
                "vocab.max-answer-words", quiz.maxAnswerWords(), 0, 10, 1, " mot(s)", null);

        // ── Options et récompense ──
        toggle(19, Material.SPYGLASS, "Indice : première lettre", "vocab.hint", quiz.hint(),
                List.of("<gray>Affiche la première lettre", "<gray>de chaque réponse (ex : s…)."), null);
        toggle(20, Material.DRAGON_HEAD, "Barre de temps", "vocab.bossbar", quiz.bossBar(),
                List.of("<gray>Barre en haut de l'écran avec", "<gray>les mots et le temps restant."), null);
        number(21, Material.EXPERIENCE_BOTTLE, "<green><bold>XP du gagnant", List.of("<gray>Points d'expérience (pas des niveaux).", "<gray>30 points ≈ 3 niveaux au début."),
                "vocab.reward.xp", quiz.rewardXp(), 0, 500, 5, " XP", null);
        toggle(22, Material.NAME_TAG, "Tag Polyglotte", "vocab.reward.tag", quiz.tagEnabled(),
                List.of("<gray>Le joueur qui a le meilleur temps", "<gray>du serveur porte " + quiz.tagText() + "<gray>", "<gray>après son pseudo (tab list, tête, chat)", "<gray>jusqu'à ce que quelqu'un fasse mieux.",
                        "<dark_gray>Texte : vocab.reward.tag-text"), () -> plugin.ranks().refreshAll());

        if (quiz.running()) {
            set(24, Items.item(Material.BARRIER, "<red><bold>Annuler la question", "<gray>Arrête la question en cours", "<gray>et donne les réponses.", "", "<yellow>▸ Clic"),
                    click -> {
                        quiz.cancel();
                        refresh();
                    });
        } else {
            set(24, Items.item(Material.BELL, "<gold><bold>Poser une question maintenant", "<gray>Lance une question tout de suite",
                    "<gray>(liste « " + Text.escape(quiz.activeListName()) + " »).", "", "<yellow>▸ Clic"), click -> {
                String error = quiz.ask();
                if (error != null) {
                    playError();
                    Text.send(viewer, "<prefix><red>" + Text.escape(error));
                    return;
                }
                closeLater();
            });
        }

        List<VocabQuiz.Row> top = quiz.leaderboard();
        List<String> topLore = new ArrayList<>();
        if (top.isEmpty()) {
            topLore.add("<dark_gray>Personne n'a encore gagné.");
        }
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            VocabQuiz.Row row = top.get(i);
            topLore.add("<dark_gray>" + (i + 1) + ". <white>" + Text.escape(row.name()) + " <gray>— " + row.wins() + " victoire" + (row.wins() > 1 ? "s" : "")
                    + (row.bestMillis() > 0 ? " <dark_gray>· " + VocabQuiz.seconds(row.bestMillis()) : ""));
        }
        topLore.add("");
        topLore.add("<yellow>▸ Clic : classement dans le chat");
        topLore.add("<red>▸ Maj + clic droit : tout remettre à zéro");
        set(25, Items.item(Material.GOLDEN_HELMET, "<gold><bold>Classement", topLore), click -> {
            if (click.isShiftClick() && click.isRightClick()) {
                plugin.prompts().ask(viewer, "<white>Remettre à zéro le classement et le tag Polyglotte ? <gray>Écris <red>oui</red> pour confirmer.", input -> {
                    if (input.trim().equalsIgnoreCase("oui")) {
                        quiz.reset();
                        Text.send(viewer, "<prefix><gray>Classement du vocabulaire remis à zéro.");
                    } else {
                        Text.send(viewer, "<prefix><gray>Rien n'a été effacé.");
                    }
                    new VocabMenu(plugin, viewer).open();
                }, () -> new VocabMenu(plugin, viewer).open());
                return;
            }
            closeLater();
            quiz.top(viewer);
        });

        // ── Listes de mots ──
        List<VocabQuiz.WordList> lists = quiz.lists();
        int index = 0;
        for (VocabQuiz.WordList list : lists) {
            if (index >= LIST_SLOTS.length - 2) {
                break;
            }
            listItem(LIST_SLOTS[index++], quiz, list, list.id().equals(activeId));
        }
        if (lists.size() >= 2) {
            boolean all = VocabQuiz.ALL.equals(activeId);
            List<String> lore = new ArrayList<>();
            lore.add("<gray>Mélange les mots de toutes les listes");
            lore.add("<gray>(" + quiz.prompts(VocabQuiz.ALL).size() + " mots à deviner).");
            lore.add("");
            lore.add(all ? "<green><bold>✔ LISTE UTILISÉE" : "<yellow>▸ Clic : utiliser toutes les listes");
            ItemStack item = Items.item(Material.CHISELED_BOOKSHELF, (all ? "<green><bold>" : "<aqua><bold>") + "Toutes les listes", lore);
            set(LIST_SLOTS[index++], all ? Items.glow(item) : item, click -> {
                if (all) {
                    playError();
                    return;
                }
                quiz.setActiveList(VocabQuiz.ALL);
                refresh();
            });
        }
        set(LIST_SLOTS[index], Items.item(Material.LIME_STAINED_GLASS_PANE, "<green><bold>+ Nouvelle liste",
                "<gray>Crée une liste de mots vide,", "<gray>puis ajoute tes mots.", "", "<yellow>▸ Clic"), click ->
                plugin.prompts().ask(viewer, "<white>Nom de la nouvelle liste ? <gray>(ex : La cuisine)", input -> {
                    String name = input.trim();
                    if (name.isEmpty() || name.length() > 40) {
                        Text.send(viewer, "<prefix><red>Nom invalide (1 à 40 caractères).");
                        new VocabMenu(plugin, viewer).open();
                        return;
                    }
                    String id = quiz.createList(name);
                    Text.send(viewer, "<prefix><gray>Liste <white>" + Text.escape(name) + "</white> créée. Ajoute des mots avec le bouton <green>+ Ajouter</green>.");
                    new VocabWordsMenu(plugin, viewer, id, 0).open();
                }, () -> new VocabMenu(plugin, viewer).open()));

        // ── Bas du menu ──
        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.GAMES)));
        set(49, Items.item(Material.KNOWLEDGE_BOOK, "<aqua><bold>Recharger " + VocabQuiz.FILE,
                "<gray>Après avoir modifié le fichier à la main", "<gray>(plugins/XSMP/" + VocabQuiz.FILE + ").", "", "<yellow>▸ Clic"), click -> {
            quiz.load();
            plugin.ranks().refreshAll();
            playSuccess();
            refresh();
        });
        set(53, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }

    private void listItem(int slot, VocabQuiz quiz, VocabQuiz.WordList list, boolean active) {
        List<Vocab.Prompt> prompts = quiz.prompts(list.id());
        List<String> lore = new ArrayList<>();
        lore.add("<gray>" + list.words().size() + " ligne" + (list.words().size() > 1 ? "s" : "") + " · <white>" + prompts.size() + "</white> mots à deviner");
        lore.add("");
        for (int i = 0; i < Math.min(6, prompts.size()); i++) {
            Vocab.Prompt p = prompts.get(i);
            lore.add("<dark_gray>• <#ffe08a>" + Text.escape(p.french()) + " <dark_gray>→ <gray>" + Text.escape(p.shownAnswers()));
        }
        if (prompts.size() > 6) {
            lore.add("<dark_gray>  ... et " + (prompts.size() - 6) + " autres");
        }
        if (prompts.isEmpty()) {
            lore.add("<dark_gray>Aucun mot pour l'instant.");
        }
        lore.add("");
        lore.add(active ? "<green><bold>✔ LISTE UTILISÉE" : "<yellow>▸ Clic gauche : utiliser cette liste");
        lore.add("<yellow>▸ Clic droit : voir / modifier les mots");
        lore.add("<red>▸ Maj + clic droit : supprimer la liste");
        ItemStack item = Items.item(active ? Material.ENCHANTED_BOOK : Material.BOOK, (active ? "<green><bold>" : "<aqua><bold>") + Text.escape(list.name()), lore);
        set(slot, item, click -> {
            if (click.isRightClick() && click.isShiftClick()) {
                plugin.prompts().ask(viewer, "<white>Supprimer la liste <aqua>" + Text.escape(list.name()) + "</aqua> (" + list.words().size()
                        + " mots) ? <gray>Écris <red>oui</red> pour confirmer.", input -> {
                    if (input.trim().equalsIgnoreCase("oui")) {
                        quiz.deleteList(list.id());
                        Text.send(viewer, "<prefix><gray>Liste <white>" + Text.escape(list.name()) + "</white> supprimée.");
                    } else {
                        Text.send(viewer, "<prefix><gray>La liste n'a pas été supprimée.");
                    }
                    new VocabMenu(plugin, viewer).open();
                }, () -> new VocabMenu(plugin, viewer).open());
                return;
            }
            if (click.isRightClick()) {
                navigate(new VocabWordsMenu(plugin, viewer, list.id(), 0));
                return;
            }
            if (active) {
                playError();
                return;
            }
            if (prompts.isEmpty()) {
                playError();
                Text.send(viewer, "<prefix><red>Cette liste n'a aucun mot à deviner : ajoute des mots d'abord (clic droit).");
                return;
            }
            quiz.setActiveList(list.id());
            refresh();
        });
    }
}
