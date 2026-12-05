package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Vocab;
import fr.slipers.xsmp.feature.VocabQuiz;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Jeu de vocabulaire (menu vanilla) : délai, nombre de mots, temps de réponse, récompense, choix et modification
 * des listes de mots (vocabulaire.yml).
 */
public final class VocabMenu extends Screen {

    private static final String CYAN = "<#7fe7ff>";

    public VocabMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return CYAN + "<bold>✎ Jeu de vocabulaire";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.GAMES);
    }

    @Override
    protected void build() {
        VocabQuiz quiz = plugin.vocab();
        String activeId = quiz.activeListId();
        int usable = quiz.prompts(activeId).size();
        int words = quiz.wordCount();
        String holder = quiz.tagHolderName();
        text("<gray>Toutes les <white>" + quiz.intervalMinutes() + " min</white>, le chat donne <white>" + words + " mot" + (words > 1 ? "s" : "")
                        + "</white> en français à traduire",
                "<gray>en anglais. Le plus rapide gagne (réponses cachées aux autres).",
                "<gray>Liste : <white>" + Text.escape(quiz.activeListName()) + "</white> <dark_gray>(" + usable + " mots) <dark_gray>• "
                        + (!quiz.enabled() ? "<red>désactivé"
                        : quiz.running() ? "<green>question en cours"
                        : "<gray>prochaine dans <white>" + Durations.formatLong(Math.max(1, quiz.secondsUntilNext()))),
                "<gray>Polyglotte : <white>" + (holder == null ? "personne" : Text.escape(holder))
                        + " <dark_gray>• Fichier : plugins/XSMP/" + VocabQuiz.FILE);

        // ── Déroulement ──
        configToggle(Icon.of(Material.LIME_DYE), "<white>Jeu activé", "vocab.enabled", true,
                List.of("<gray>Pose une question toutes les", "<gray><white>" + quiz.intervalMinutes() + " minutes</white> dans le chat."), quiz::rescheduled);
        if (quiz.running()) {
            button(Icon.item("barrier"), "<red>Annuler la question", List.of("<gray>Arrête la question en cours", "<gray>et donne les réponses."), () -> {
                quiz.cancel();
                done("Question annulée.");
            });
        } else {
            button(Icon.of(Material.BELL), "<gold>Poser une question", List.of("<gray>Lance une question tout de suite",
                    "<gray>(liste « " + Text.escape(quiz.activeListName()) + " »)."), () -> {
                String error = quiz.ask();
                if (error != null) {
                    fail(error);
                    return;
                }
                close();
            });
        }
        configNumber(Icon.of(Material.CLOCK), "<white>Délai", List.of("<gray>Minutes entre la fin d'une question", "<gray>et la suivante."),
                "vocab.interval-minutes", quiz.intervalMinutes(), 1, 120, 1, " min", quiz::rescheduled);
        configNumber(Icon.of(Material.PAPER), "<white>Mots par question", List.of("<gray>Combien de mots français à", "<gray>traduire à chaque question."),
                "vocab.words", words, 1, 10, 1, "", null);
        configNumber(Icon.of(Material.HOPPER), "<white>Temps pour répondre", List.of("<gray>Ensuite, les réponses sont", "<gray>données dans le chat."),
                "vocab.answer-seconds", quiz.answerSeconds(), 15, 300, 5, " s", null);
        configNumber(Icon.of(Material.PLAYER_HEAD), "<white>Joueurs minimum", List.of("<gray>Pas de question s'il y a moins de", "<gray>joueurs actifs (pas AFK, pas en vanish)."),
                "vocab.min-players", quiz.minPlayers(), 1, 20, 1, "", null);
        configNumber(Icon.of(Material.FEATHER), "<white>Fautes tolérées", List.of("<gray>0 = orthographe exacte.", "<gray>1 : mots de 5 lettres et plus,",
                        "<gray>2 : mots de 8 lettres et plus.", "<dark_gray>Majuscules, accents et the/a/an/to", "<dark_gray>ne comptent jamais."),
                "vocab.typos", quiz.typos(), 0, 2, 1, "", null);
        configNumber(Icon.of(Material.BOOKSHELF), "<white>Réponses max", List.of("<gray>Les réponses de plus de X mots", "<gray>(les proverbes) ne sont jamais", "<gray>demandées. 0 = pas de limite."),
                "vocab.max-answer-words", quiz.maxAnswerWords(), 0, 10, 1, " mot(s)", null);

        // ── Options et récompense ──
        configToggle(Icon.of(Material.SPYGLASS), "<white>Indice : 1re lettre", "vocab.hint", true,
                List.of("<gray>Affiche la première lettre", "<gray>de chaque réponse (ex : s…)."), null);
        configToggle(Icon.of(Material.DRAGON_HEAD), "<white>Barre de temps", "vocab.bossbar", true,
                List.of("<gray>Barre en haut de l'écran avec", "<gray>les mots et le temps restant."), null);
        configNumber(Icon.of(Material.EXPERIENCE_BOTTLE), "<white>XP du gagnant", List.of("<gray>Points d'expérience (pas des niveaux).", "<gray>30 points ≈ 3 niveaux au début."),
                "vocab.reward.xp", quiz.rewardXp(), 0, 500, 5, " XP", null);
        configToggle(Icon.of(Material.NAME_TAG), "<white>Tag Polyglotte", "vocab.reward.tag", true,
                List.of("<gray>Le joueur qui a le meilleur temps", "<gray>du serveur porte " + quiz.tagText() + "<gray>", "<gray>après son pseudo (tab list, tête, chat)",
                        "<gray>jusqu'à ce que quelqu'un fasse mieux.", "<dark_gray>Texte : vocab.reward.tag-text"), () -> plugin.ranks().refreshAll());

        // ── Classement ──
        List<VocabQuiz.Row> top = quiz.leaderboard();
        List<String> topTip = new ArrayList<>();
        if (top.isEmpty()) {
            topTip.add("<dark_gray>Personne n'a encore gagné.");
        }
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            VocabQuiz.Row row = top.get(i);
            topTip.add("<dark_gray>" + (i + 1) + ". <white>" + Text.escape(row.name()) + " <gray>— " + row.wins() + " victoire" + (row.wins() > 1 ? "s" : "")
                    + (row.bestMillis() > 0 ? " <dark_gray>· " + VocabQuiz.seconds(row.bestMillis()) : ""));
        }
        topTip.add("");
        topTip.add("<yellow>▸ Clic : classement complet dans le chat");
        button(Icon.of(Material.GOLDEN_HELMET), "<gold>Classement", topTip, () -> {
            close();
            quiz.top(viewer);
        });
        button(Icon.of(Material.TNT), "<red>Remettre à zéro", List.of("<gray>Efface le classement et le", "<gray>tag Polyglotte."),
                () -> confirm("Remettre le classement à zéro ?", List.of("<gray>Les victoires, les meilleurs temps et le", "<gray>tag Polyglotte seront effacés."),
                        "<red>Tout effacer", () -> {
                            quiz.reset();
                            new VocabMenu(plugin, viewer).done("Classement du vocabulaire remis à zéro.");
                        }));

        // ── Listes de mots ──
        for (VocabQuiz.WordList list : quiz.lists()) {
            boolean active = list.id().equals(activeId);
            List<Vocab.Prompt> prompts = quiz.prompts(list.id());
            List<String> tip = new ArrayList<>(preview(list, prompts));
            tip.add("");
            tip.add(active ? "<green>✔ Liste utilisée" : "<yellow>▸ Clic : utiliser, voir les mots, supprimer...");
            button(Icon.of(active ? Material.ENCHANTED_BOOK : Material.BOOK), (active ? "<green>" : "<aqua>") + Text.escape(list.name())
                    + " <dark_gray>" + prompts.size(), tip, () -> new ListScreen(list.id()).open());
        }
        if (quiz.lists().size() >= 2) {
            boolean all = VocabQuiz.ALL.equals(activeId);
            button(Icon.of(Material.CHISELED_BOOKSHELF), (all ? "<green>" : "<aqua>") + "Toutes les listes" + (all ? " ✔" : ""), List.of(
                    "<gray>Mélange les mots de toutes les listes", "<gray>(" + quiz.prompts(VocabQuiz.ALL).size() + " mots à deviner).",
                    "", all ? "<green>✔ Liste utilisée" : "<yellow>▸ Clic : utiliser toutes les listes"), () -> {
                if (!all) {
                    quiz.setActiveList(VocabQuiz.ALL);
                }
                refresh();
            });
        }
        button(Icon.of(Material.WRITABLE_BOOK), "<green>＋ Nouvelle liste", List.of("<gray>Crée une liste de mots vide,", "<gray>puis ajoute tes mots."),
                () -> askText("Nouvelle liste", List.of("<gray>Nom de la nouvelle liste ?", "<dark_gray>Exemple : La cuisine"), "", 40, 1, input -> {
                    String name = input.strip();
                    if (name.isEmpty()) {
                        return "Le nom ne peut pas être vide.";
                    }
                    String id = quiz.createList(name);
                    new VocabWordsMenu(plugin, viewer, id, 0).done("Liste <white>" + Text.escape(name) + "</white> créée : ajoute des mots.");
                    return null;
                }));
        button(Icon.of(Material.KNOWLEDGE_BOOK), "<aqua>Recharger le fichier", List.of("<gray>Après avoir modifié le fichier à la main", "<gray>(plugins/XSMP/" + VocabQuiz.FILE + ")."), () -> {
            quiz.load();
            plugin.ranks().refreshAll();
            done(VocabQuiz.FILE + " rechargé.");
        });
    }

    private static List<String> preview(VocabQuiz.WordList list, List<Vocab.Prompt> prompts) {
        List<String> lines = new ArrayList<>();
        lines.add("<gray>" + list.words().size() + " ligne" + (list.words().size() > 1 ? "s" : "") + " · <white>" + prompts.size() + "</white> mots à deviner");
        lines.add("");
        for (int i = 0; i < Math.min(6, prompts.size()); i++) {
            Vocab.Prompt p = prompts.get(i);
            lines.add("<dark_gray>• <#ffe08a>" + Text.escape(p.french()) + " <dark_gray>→ <gray>" + Text.escape(p.shownAnswers()));
        }
        if (prompts.size() > 6) {
            lines.add("<dark_gray>  ... et " + (prompts.size() - 6) + " autres");
        }
        if (prompts.isEmpty()) {
            lines.add("<dark_gray>Aucun mot pour l'instant.");
        }
        return lines;
    }

    // ───────────────────────────── Une liste ─────────────────────────────

    private final class ListScreen extends Screen {
        private final String id;

        ListScreen(String id) {
            super(VocabMenu.this.plugin, VocabMenu.this.viewer);
            this.id = id;
        }

        private VocabQuiz.WordList list() {
            for (VocabQuiz.WordList l : plugin.vocab().lists()) {
                if (l.id().equals(id)) {
                    return l;
                }
            }
            return null;
        }

        @Override
        protected String title() {
            VocabQuiz.WordList l = list();
            return CYAN + "<bold>Liste : " + (l == null ? "?" : Text.escape(l.name()));
        }

        @Override
        protected Screen back() {
            return new VocabMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            VocabQuiz quiz = plugin.vocab();
            VocabQuiz.WordList list = list();
            if (list == null) {
                text("<red>Cette liste n'existe plus.");
                return;
            }
            List<Vocab.Prompt> prompts = quiz.prompts(id);
            boolean active = id.equals(quiz.activeListId());
            text(preview(list, prompts));
            if (!active) {
                button(Icon.gui("icon/checkmark"), "<green>Utiliser cette liste", () -> {
                    if (prompts.isEmpty()) {
                        fail("Cette liste n'a aucun mot à deviner : ajoute des mots d'abord.");
                        return;
                    }
                    quiz.setActiveList(id);
                    new VocabMenu(plugin, viewer).done("Liste <white>" + Text.escape(list.name()) + "</white> utilisée.");
                });
            }
            button(Icon.of(Material.WRITABLE_BOOK), "<white>Voir / modifier les mots", () -> new VocabWordsMenu(plugin, viewer, id, 0).open());
            button(Icon.item("barrier"), "<red>Supprimer la liste", () -> confirm("Supprimer « " + Text.escape(list.name()) + " » ?",
                    List.of("<gray>La liste et ses <white>" + list.words().size() + "</white> mots seront supprimés."), "<red>Supprimer", () -> {
                        quiz.deleteList(id);
                        new VocabMenu(plugin, viewer).done("Liste <white>" + Text.escape(list.name()) + "</white> supprimée.");
                    }));
        }
    }
}
