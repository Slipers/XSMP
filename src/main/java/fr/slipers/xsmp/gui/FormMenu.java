package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Question;
import fr.slipers.xsmp.util.Text;
import fr.slipers.xsmp.web.WebEditor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Le formulaire de candidature (menu vanilla) : les questions dans l'ordre où le candidat les voit.
 */
public final class FormMenu extends Screen {

    private static final String PINK = "<" + ApplicationManager.PINK + ">";

    public FormMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return PINK + "<bold>☰ Formulaire</bold> <dark_gray>(" + plugin.applications().questions().size() + " questions)";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS);
    }

    static Material icon(Question.Type type) {
        return switch (type) {
            case TEXT -> Material.WRITABLE_BOOK;
            case YES_NO -> Material.LEVER;
            case CHOICE -> Material.HOPPER;
            case RULES -> Material.WRITTEN_BOOK;
        };
    }

    /** Résumé de la question (type, réponses acceptées...). */
    static List<String> summary(Question q) {
        List<String> lines = new ArrayList<>();
        lines.add("<dark_gray>" + q.type().label());
        for (String line : ApplicationManager.wrap(q.text(), 38)) {
            lines.add("<white>" + Text.escape(line));
        }
        lines.add("");
        switch (q.type()) {
            case TEXT -> lines.add("<gray>Longueur : <white>" + q.minLength() + " à " + q.maxLength() + " caractères");
            case YES_NO, CHOICE -> {
                List<String> options = q.options();
                for (int i = 0; i < options.size(); i++) {
                    boolean ok = q.acceptable(i);
                    lines.add((ok ? "<green>  ✔ " : "<red>  ✖ ") + (q.type() == Question.Type.CHOICE ? Question.letter(i) + " · " : "") + Text.escape(options.get(i)));
                }
                lines.add(q.accepted().isEmpty() ? "<dark_gray>Toutes les réponses sont acceptées." : "<dark_gray>✖ = refus automatique de la candidature.");
            }
            case RULES -> lines.add("<gray>Règlement de <white>" + q.pages().size() + " page(s)</white> <gray>+ J'accepte / Je refuse");
        }
        return lines;
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        List<Question> questions = apps.questions();
        text("<gray>Les questions posées aux nouveaux joueurs, dans cet ordre, une par",
                "<gray>écran dans un menu. Le candidat relit tout avant d'envoyer.",
                "<dark_gray>Clique sur une question pour la modifier ou la déplacer.");
        if (questions.isEmpty()) {
            text("", "<gold>Aucune question : <gray>les candidatures ne peuvent pas être activées.",
                    "<gray>Ajoute tes questions ou pars du <white>formulaire d'exemple</white>.");
        }
        for (int i = 0; i < questions.size(); i++) {
            Question q = questions.get(i);
            List<String> tip = summary(q);
            tip.add("");
            tip.add("<yellow>▸ Clic : modifier");
            List<String> first = ApplicationManager.wrap(q.text(), 22);
            button(Icon.of(icon(q.type())), PINK + (i + 1) + ". <white>" + Text.escape(first.getFirst()) + (first.size() > 1 ? "…" : ""), tip,
                    () -> new QuestionMenu(plugin, viewer, q).open());
        }
        if (questions.size() < WebEditor.MAX_QUESTIONS) {
            button(Icon.of(Material.LIME_DYE), "<green>＋ Ajouter une question", List.of("<gray>Écris la question, puis choisis", "<gray>son type."),
                    () -> askText("Nouvelle question", List.of("<gray>Écris la nouvelle question :"), "", WebEditor.MAX_QUESTION_LENGTH, 3, input -> {
                        String text = input.strip();
                        if (text.isEmpty()) {
                            return "La question ne peut pas être vide.";
                        }
                        Question q = new Question(Question.newId(), Question.Type.TEXT, text);
                        questions.add(q);
                        apps.saveForm();
                        new QuestionMenu(plugin, viewer, q).done("Question ajoutée : choisis son type.");
                        return null;
                    }));
        }
        button(Icon.of(Material.SPYGLASS), "<" + ApplicationManager.BLUE + ">Aperçu", List.of("<gray>Le menu exactement comme un", "<gray>candidat le voit (rien n'est enregistré)."),
                () -> ApplyScreen.preview(plugin, viewer, new FormMenu(plugin, viewer)));
        List<String> exampleTip = new ArrayList<>();
        exampleTip.add("<gray>Un formulaire prêt à l'emploi, à adapter :");
        for (Question q : Question.defaults()) {
            List<String> lines = ApplicationManager.wrap(q.text(), 34);
            exampleTip.add("<dark_gray>  • <white>" + Text.escape(lines.getFirst()) + (lines.size() > 1 ? "…" : "") + " <dark_gray>(" + q.type().label() + ")");
        }
        if (!questions.isEmpty()) {
            exampleTip.add("");
            exampleTip.add("<red>Remplace tes questions actuelles.");
        }
        button(Icon.of(Material.WATER_BUCKET), "<white>Formulaire d'exemple", exampleTip, () -> {
            if (questions.isEmpty()) {
                loadExample(apps, questions);
            } else {
                confirm("Charger l'exemple ?", List.of("<gray>Toutes tes questions seront remplacées", "<gray>par celles de l'exemple."), "<red>Remplacer",
                        () -> loadExample(apps, questions));
            }
        });
        button(Icon.of(Material.MAP), "<" + ApplicationManager.BLUE + ">✎ Éditeur web", WebEditor.tooltip(), () -> {
            close();
            plugin.webEditor().open(viewer);
        });
    }

    private void loadExample(ApplicationManager apps, List<Question> questions) {
        questions.clear();
        questions.addAll(Question.defaults());
        apps.saveForm();
        new FormMenu(plugin, viewer).done("Formulaire d'exemple chargé. <gray>Adapte les questions, puis active les candidatures dans Réglages.");
    }
}
