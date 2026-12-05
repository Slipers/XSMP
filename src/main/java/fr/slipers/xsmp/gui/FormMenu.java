package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Question;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Le formulaire de candidature : liste des questions dans l'ordre où le candidat les voit.
 */
public final class FormMenu extends Menu {

    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};

    private boolean confirmReset;

    public FormMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<" + ApplicationManager.PINK + "><bold>Formulaire</bold></" + ApplicationManager.PINK + "> <dark_gray>(" + plugin.applications().questions().size() + " questions)";
    }

    @Override
    protected Menu copy() {
        return new FormMenu(plugin, viewer);
    }

    static Material icon(Question.Type type) {
        return switch (type) {
            case TEXT -> Material.WRITABLE_BOOK;
            case YES_NO -> Material.LEVER;
            case CHOICE -> Material.HOPPER;
            case RULES -> Material.WRITTEN_BOOK;
        };
    }

    /** Résumé de la question pour les lores (type, réponses acceptées...). */
    static List<String> summary(Question q) {
        List<String> lore = new ArrayList<>();
        lore.add("<dark_gray>" + q.type().label());
        lore.add("");
        for (String line : ApplicationManager.wrap(q.text(), 38)) {
            lore.add("<white>" + Text.escape(line));
        }
        lore.add("");
        switch (q.type()) {
            case TEXT -> lore.add("<gray>Longueur : <white>" + q.minLength() + " à " + q.maxLength() + " caractères");
            case YES_NO, CHOICE -> {
                List<String> options = q.options();
                for (int i = 0; i < options.size(); i++) {
                    boolean ok = q.acceptable(i);
                    lore.add((ok ? "<green>  ✔ " : "<red>  ✖ ") + (q.type() == Question.Type.CHOICE ? Question.letter(i) + " · " : "") + Text.escape(options.get(i)));
                }
                if (q.accepted().isEmpty()) {
                    lore.add("<dark_gray>Toutes les réponses sont acceptées.");
                } else {
                    lore.add("<dark_gray>✖ = refus automatique de la candidature.");
                }
            }
            case RULES -> lore.add("<gray>Livre de <white>" + q.pages().size() + " page(s)</white> <gray>+ page J'accepte / Je refuse");
        }
        return lore;
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        List<Question> questions = apps.questions();

        set(4, Items.glow(Items.item(Material.BOOK, "<gradient:#ffb347:#ff5e62><bold>☰ Formulaire de candidature</bold></gradient>",
                "<gray>Les questions posées aux nouveaux joueurs,", "<gray>dans cet ordre, une par une dans le chat.", "",
                "<white>Réponse libre <dark_gray>· fenêtre de saisie (bouton [Réponse])",
                "<white>Oui / Non <dark_gray>· deux boutons dans le chat",
                "<white>Choix multiple <dark_gray>· un bouton par choix",
                "<white>Règlement <dark_gray>· livre à lire jusqu'au bout", "",
                "<gray>Le candidat voit un récapitulatif avec", "<gray>[Modifier] avant d'envoyer.")));

        for (int i = 0; i < Math.min(SLOTS.length, questions.size()); i++) {
            Question q = questions.get(i);
            int index = i;
            List<String> lore = summary(q);
            lore.add("");
            lore.add("<yellow>▸ Clic : modifier");
            lore.add("<yellow>▸ Maj + clic gauche : monter <dark_gray>• <yellow>Maj + clic droit : descendre");
            set(SLOTS[i], Items.amount(Items.item(icon(q.type()), "<" + ApplicationManager.PINK + "><bold>Question " + (i + 1), lore), i + 1), click -> {
                if (click.isShiftClick()) {
                    int target = index + (click.isRightClick() ? 1 : -1);
                    if (target < 0 || target >= questions.size()) {
                        playError();
                        return;
                    }
                    Collections.swap(questions, index, target);
                    apps.saveForm();
                    refresh();
                    return;
                }
                navigate(new QuestionMenu(plugin, viewer, q));
            });
        }
        if (questions.isEmpty()) {
            set(22, Items.item(Material.FEATHER, "<gray>Aucune question",
                    "<gray>Les candidatures ne peuvent pas être", "<gray>activées tant que le formulaire est vide.", "",
                    "<white>▸ <gray>Ajoute tes questions avec <green>+ Ajouter", "<white>▸ <gray>ou pars de l'<white>exemple</white> <dark_gray>(seau d'eau)"));
        }

        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS)));
        if (questions.size() < SLOTS.length) {
            set(47, Items.item(Material.LIME_DYE, "<green><bold>+ Ajouter une question",
                            "<gray>Tu écris la question dans le chat,", "<gray>puis tu choisis son type.", "", "<yellow>▸ Clic"),
                    click -> plugin.prompts().ask(viewer, "<white>Écris la nouvelle question :", input -> {
                        Question q = new Question(Question.newId(), Question.Type.TEXT, input.trim());
                        questions.add(q);
                        apps.saveForm();
                        new QuestionMenu(plugin, viewer, q).open();
                    }, () -> copy().open()));
        } else {
            set(47, Items.item(Material.GRAY_DYE, "<gray>Nombre maximum de questions atteint"));
        }
        set(49, Items.item(Material.SPYGLASS, "<" + ApplicationManager.BLUE + "><bold>Aperçu dans le chat",
                        "<gray>Affiche toutes les questions comme", "<gray>les candidats les voient.", "", "<yellow>▸ Clic"),
                click -> {
                    closeLater();
                    apps.preview(viewer);
                });
        if (confirmReset) {
            set(51, Items.glow(Items.item(Material.TNT, "<red><bold>Confirmer ?", "<gray>Remplace toutes les questions", "<gray>par celles de l'exemple.", "", "<red>▸ Clic pour confirmer")),
                    click -> loadExample(apps, questions));
        } else {
            List<String> exampleLore = new ArrayList<>();
            exampleLore.add("<gray>Un formulaire prêt à l'emploi, à adapter :");
            for (Question q : Question.defaults()) {
                List<String> lines = ApplicationManager.wrap(q.text(), 34);
                exampleLore.add("<dark_gray>  • <white>" + Text.escape(lines.getFirst()) + (lines.size() > 1 ? "…" : "") + " <dark_gray>(" + q.type().label() + ")");
            }
            exampleLore.add("");
            exampleLore.add(questions.isEmpty() ? "<yellow>▸ Clic pour le charger" : "<yellow>▸ Clic <dark_gray>(remplace tes questions)");
            set(51, Items.item(Material.WATER_BUCKET, "<white><bold>Formulaire d'exemple", exampleLore),
                    click -> {
                        if (questions.isEmpty()) {
                            loadExample(apps, questions);
                        } else {
                            confirmReset = true;
                            refresh();
                        }
                    });
        }
        set(8, fr.slipers.xsmp.web.WebEditor.button(), click -> {
            closeLater();
            plugin.webEditor().open(viewer);
        });
        set(53, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }

    private void loadExample(ApplicationManager apps, List<Question> questions) {
        questions.clear();
        questions.addAll(Question.defaults());
        apps.saveForm();
        playSuccess();
        Text.send(viewer, "<prefix><green>Formulaire d'exemple chargé.</green> <gray>Modifie les questions, puis active les candidatures dans Réglages.");
        confirmReset = false;
        // Rouvert pour que le titre affiche le nouveau nombre de questions
        navigate(new FormMenu(plugin, viewer));
    }
}
