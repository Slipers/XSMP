package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Question;
import fr.slipers.xsmp.util.Text;
import fr.slipers.xsmp.web.WebEditor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.WritableBookMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Une question du formulaire (menu vanilla) : texte, type, réponses acceptées, longueur, règlement, ordre.
 */
public final class QuestionMenu extends Screen {

    private static final String PINK = "<" + ApplicationManager.PINK + ">";
    private static final String BLUE = "<" + ApplicationManager.BLUE + ">";
    private static final int MAX_PAGES = 50;

    private final Question question;

    public QuestionMenu(XSMPPlugin plugin, Player viewer, Question question) {
        super(plugin, viewer);
        this.question = question;
    }

    private int number() {
        return plugin.applications().questions().indexOf(question) + 1;
    }

    private boolean exists() {
        return plugin.applications().questions().contains(question);
    }

    private void save() {
        plugin.applications().saveForm();
    }

    @Override
    protected String title() {
        return PINK + "<bold>Question " + number() + "</bold> <dark_gray>• <gray>" + question.type().label();
    }

    @Override
    protected Screen back() {
        return new FormMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        if (!exists()) {
            text("<red>Cette question a été supprimée.");
            return;
        }
        List<Question> questions = plugin.applications().questions();
        int index = questions.indexOf(question);
        text(FormMenu.summary(question));

        // ── Texte, type, aperçu, ordre ──
        button(Icon.of(Material.OAK_SIGN), "<white>✎ Texte de la question", List.of("<gray>Réécrire la question."),
                () -> askText("Texte de la question", List.of("<gray>Nouveau texte de la question :"), question.text(), WebEditor.MAX_QUESTION_LENGTH, 3, input -> {
                    String text = input.strip();
                    if (text.isEmpty()) {
                        return "La question ne peut pas être vide.";
                    }
                    question.text(text);
                    save();
                    return null;
                }));
        List<String> typeTip = new ArrayList<>();
        for (Question.Type t : Question.Type.values()) {
            boolean current = t == question.type();
            typeTip.add((current ? "<white>▶ " : "<dark_gray>  ") + t.label());
            if (current) {
                typeTip.add("<gray>    " + t.description());
            }
        }
        typeTip.add("");
        typeTip.add("<yellow>▸ Clic : type suivant");
        button(Icon.of(FormMenu.icon(question.type())), "<gold>Type : <white>" + question.type().label(), typeTip, () -> {
            question.type(question.type().next());
            if (question.type() == Question.Type.CHOICE && question.choices().isEmpty()) {
                question.choices().addAll(List.of("Choix A", "Choix B"));
            }
            if (question.type() == Question.Type.RULES && question.pages().isEmpty()) {
                question.pages().add("<bold>Règlement</bold>\n\n1. Respecte les autres joueurs.\n2. Pas de triche.\n3. Pas de grief.");
            }
            save();
            refresh();
        });
        button(Icon.of(Material.SPYGLASS), BLUE + "Aperçu", List.of("<gray>Cette question comme le", "<gray>candidat la voit."),
                () -> ApplyScreen.previewQuestion(plugin, viewer, question.id(), new QuestionMenu(plugin, viewer, question)));
        if (index > 0) {
            button(Icon.NONE, "<gray>▲ Monter", () -> {
                Collections.swap(questions, index, index - 1);
                save();
                refresh();
            });
        }
        if (index < questions.size() - 1) {
            button(Icon.NONE, "<gray>▼ Descendre", () -> {
                Collections.swap(questions, index, index + 1);
                save();
                refresh();
            });
        }

        // ── Selon le type ──
        switch (question.type()) {
            case TEXT -> buildText();
            case YES_NO -> buildYesNo();
            case CHOICE -> buildChoices();
            case RULES -> buildRules();
        }

        button(Icon.item("barrier"), "<red>Supprimer la question", () -> confirm("Supprimer la question " + number() + " ?",
                List.of("<white>" + Text.escape(question.text())), "<red>Supprimer", () -> {
                    if (plugin.applications().switchedOn() && plugin.applications().questions().size() <= 1) {
                        fail("C'est la dernière question : désactive d'abord les candidatures.");
                        return;
                    }
                    plugin.applications().questions().remove(question);
                    save();
                    new FormMenu(plugin, viewer).done("Question supprimée.");
                }));
    }

    // ───────────────────────────── Réponse libre ─────────────────────────────

    private void buildText() {
        int max = Question.INPUT_LIMIT * 5;
        button(Icon.of(Material.STRING), "<white>Longueur minimale <gray>" + question.minLength(), List.of(
                "<gray>Réponse plus courte = le candidat", "<gray>doit la réécrire.", "", "<yellow>▸ Clic pour modifier"),
                () -> askNumber("Longueur minimale", List.of("<gray>Nombre de caractères minimum."), 0, question.maxLength(), 1, question.minLength(), " caractères", v -> {
                    question.minLength(v);
                    save();
                }));
        button(Icon.of(Material.WRITABLE_BOOK), "<white>Longueur maximale <gray>" + question.maxLength(), List.of(
                "<gray>Jusqu'à " + max + " caractères. Au-delà de 60,", "<gray>le champ de réponse a plusieurs lignes.", "", "<yellow>▸ Clic pour modifier"),
                () -> askNumber("Longueur maximale", List.of("<gray>Nombre de caractères maximum."), Math.max(1, question.minLength()), max, 5, question.maxLength(), " caractères", v -> {
                    question.maxLength(v);
                    save();
                }));
    }

    // ───────────────────────────── Oui / Non ─────────────────────────────

    private void buildYesNo() {
        TreeSet<Integer> accepted = question.accepted();
        int expected = accepted.size() == 1 ? accepted.first() : -1;
        List<String> tip = new ArrayList<>(List.of("<gray>Si le candidat donne l'autre réponse,", "<gray>sa candidature est <red>refusée automatiquement</red>",
                "<gray>(il est prévenu avant d'envoyer).", ""));
        tip.add((expected == -1 ? "<white>▶ " : "<dark_gray>  ") + "Peu importe");
        tip.add((expected == 0 ? "<white>▶ " : "<dark_gray>  ") + "<green>Oui obligatoire");
        tip.add((expected == 1 ? "<white>▶ " : "<dark_gray>  ") + "<red>Non obligatoire");
        tip.add("");
        tip.add("<yellow>▸ Clic : changer");
        Material icon = expected == -1 ? Material.GRAY_DYE : expected == 0 ? Material.LIME_DYE : Material.RED_DYE;
        String label = expected == -1 ? "<white>Réponse attendue : <gray>aucune" : expected == 0 ? "<white>Réponse attendue : <green>Oui" : "<white>Réponse attendue : <red>Non";
        button(Icon.of(icon), label, tip, () -> {
            accepted.clear();
            if (expected == -1) {
                accepted.add(0);
            } else if (expected == 0) {
                accepted.add(1);
            }
            save();
            refresh();
        });
    }

    // ───────────────────────────── Choix multiple ─────────────────────────────

    private void buildChoices() {
        List<String> choices = question.choices();
        text("", "<gray>Choix : <green>✔</green> accepté, <red>✖</red> refus automatique. <dark_gray>Tout ✔ = toute réponse convient.");
        for (int i = 0; i < choices.size(); i++) {
            int idx = i;
            boolean ok = question.acceptable(i);
            button(Icon.of(ok ? Material.LIME_STAINED_GLASS : Material.RED_STAINED_GLASS),
                    (ok ? "<green>✔ " : "<red>✖ ") + Question.letter(i) + " · <white>" + Text.escape(choices.get(i)),
                    List.of(ok ? "<green>Réponse acceptée" : "<red>Refus automatique", "", "<yellow>▸ Clic : accepter / refuser, renommer, retirer"),
                    () -> new ChoiceScreen(idx).open());
        }
        if (choices.size() < WebEditor.MAX_CHOICES) {
            button(Icon.of(Material.LIME_DYE), "<green>＋ Ajouter un choix", List.of("<gray>Jusqu'à " + WebEditor.MAX_CHOICES + " choix."),
                    () -> askText("Nouveau choix", List.of("<gray>Texte du nouveau choix :"), "", WebEditor.MAX_CHOICE_LENGTH, 1, input -> {
                        String value = input.strip();
                        if (value.isEmpty()) {
                            return "Le choix ne peut pas être vide.";
                        }
                        boolean allAccepted = question.accepted().isEmpty();
                        choices.add(value);
                        if (!allAccepted) {
                            question.accepted().add(choices.size() - 1);
                        }
                        save();
                        return null;
                    }));
        }
    }

    /** Tous les choix acceptés = aucune restriction (liste vide). */
    private void normalize() {
        if (question.accepted().size() >= question.choices().size()) {
            question.accepted().clear();
        }
    }

    private final class ChoiceScreen extends Screen {
        private final int index;

        ChoiceScreen(int index) {
            super(QuestionMenu.this.plugin, QuestionMenu.this.viewer);
            this.index = index;
        }

        @Override
        protected String title() {
            return PINK + "<bold>Choix " + Question.letter(index);
        }

        @Override
        protected Screen back() {
            return new QuestionMenu(plugin, viewer, question);
        }

        @Override
        protected void build() {
            List<String> choices = question.choices();
            if (index >= choices.size()) {
                text("<red>Ce choix n'existe plus.");
                return;
            }
            TreeSet<Integer> accepted = question.accepted();
            boolean ok = question.acceptable(index);
            text("<white>" + Text.escape(choices.get(index)), ok ? "<green>✔ Réponse acceptée" : "<red>✖ Refus automatique de la candidature");
            button(Icon.of(ok ? Material.RED_DYE : Material.LIME_DYE), ok ? "<red>Rendre éliminatoire" : "<green>Accepter cette réponse", () -> {
                if (ok) {
                    if (accepted.isEmpty()) {
                        for (int c = 0; c < choices.size(); c++) {
                            accepted.add(c);
                        }
                    }
                    accepted.remove(index);
                    if (accepted.isEmpty()) {
                        fail("Au moins un choix doit être accepté.");
                        return;
                    }
                } else {
                    accepted.add(index);
                }
                normalize();
                save();
                refresh();
            });
            button(Icon.of(Material.NAME_TAG), "<white>Renommer", () -> askText("Renommer le choix " + Question.letter(index),
                    List.of("<gray>Nouveau texte du choix :"), choices.get(index), WebEditor.MAX_CHOICE_LENGTH, 1, input -> {
                        String value = input.strip();
                        if (value.isEmpty()) {
                            return "Le choix ne peut pas être vide.";
                        }
                        choices.set(index, value);
                        save();
                        return null;
                    }));
            if (choices.size() > 2) {
                button(Icon.item("barrier"), "<red>Retirer", () -> {
                    choices.remove(index);
                    TreeSet<Integer> shifted = new TreeSet<>();
                    for (int a : accepted) {
                        if (a != index) {
                            shifted.add(a > index ? a - 1 : a);
                        }
                    }
                    accepted.clear();
                    accepted.addAll(shifted);
                    normalize();
                    save();
                    new QuestionMenu(plugin, viewer, question).done("Choix retiré.");
                });
            }
        }
    }

    // ───────────────────────────── Règlement ─────────────────────────────

    private void buildRules() {
        List<String> pages = question.pages();
        text("", "<gray>Le règlement s'affiche en entier dans le menu, avec <green>J'accepte</green>",
                "<gray>/ <red>Je refuse</red> en bas. S'il refuse, le candidat est déconnecté et",
                "<gray>devra refaire le formulaire. Pages : <white>" + pages.size());
        if (plugin.getConfig().getBoolean("applications.rules-reaccept", true)) {
            long changed = plugin.rules().changedAt();
            text("<#ffd27f>☰ À chaque modification, tous les joueurs (sauf les admins)", "<#ffd27f>devront l'accepter à nouveau à leur prochaine connexion.",
                    changed == 0 ? "<dark_gray>Pas encore modifié." : "<gray>Modifié " + ClaimMenu.ago(changed) + " <dark_gray>• <gray>déjà accepté par <white>"
                            + plugin.rules().acceptedCount() + "</white> joueur(s).");
        }
        for (int i = 0; i < Math.min(4, pages.size()); i++) {
            String plain = Text.plain(Text.mm(pages.get(i).replace("\\n", " "))).replace('\n', ' ');
            text("<dark_gray>  " + (i + 1) + ". " + Text.escape(plain.length() > 48 ? plain.substring(0, 48) + "…" : plain));
        }
        button(Icon.of(Material.WRITABLE_BOOK), "<#7bed9f>Importer le livre en main", List.of(
                "<gray>Écris ton règlement dans un livre", "<gray>(livre et plume ou livre signé), prends-le", "<gray>en main et clique ici : ses pages",
                "<gray>remplacent le règlement actuel."), this::importBook);
        if (pages.size() < MAX_PAGES) {
            button(Icon.of(Material.FEATHER), BLUE + "＋ Ajouter une page", List.of("<gray>Couleurs MiniMessage acceptées."),
                    () -> askText("Page " + (pages.size() + 1), List.of("<gray>Texte de la nouvelle page :", "<dark_gray>Retour à la ligne : une nouvelle ligne ou \\n"),
                            "", 1000, 6, input -> {
                                String value = input.strip();
                                if (value.isEmpty()) {
                                    return "La page ne peut pas être vide.";
                                }
                                pages.add(value);
                                save();
                                return null;
                            }));
        }
        if (!pages.isEmpty()) {
            button(Icon.of(Material.SHEARS), "<gold>Retirer la dernière page", () -> {
                pages.removeLast();
                save();
                done("Dernière page retirée.");
            });
            button(Icon.of(Material.SPONGE), "<red>Effacer toutes les pages", () -> confirm("Effacer le règlement ?",
                    List.of("<gray>Les " + pages.size() + " pages seront effacées."), "<red>Effacer", () -> {
                        pages.clear();
                        save();
                        new QuestionMenu(plugin, viewer, question).done("Pages effacées.");
                    }));
        }
    }

    private void importBook() {
        ItemStack hand = viewer.getInventory().getItemInMainHand();
        List<String> pages = new ArrayList<>();
        if (hand.getItemMeta() instanceof BookMeta book) {
            for (Component page : book.pages()) {
                pages.add(MiniMessage.miniMessage().serialize(page));
            }
        } else if (hand.getItemMeta() instanceof WritableBookMeta book) {
            for (String page : book.getPages()) {
                pages.add(Text.escape(page));
            }
        } else {
            fail("Prends un livre (livre et plume ou livre signé) en main.");
            return;
        }
        pages.removeIf(String::isBlank);
        if (pages.isEmpty()) {
            fail("Ce livre est vide.");
            return;
        }
        question.pages().clear();
        question.pages().addAll(pages.subList(0, Math.min(MAX_PAGES, pages.size())));
        save();
        done("Règlement importé : <white>" + question.pages().size() + " page(s)</white>.");
    }
}
