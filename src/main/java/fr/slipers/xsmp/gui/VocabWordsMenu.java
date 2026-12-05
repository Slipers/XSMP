package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Vocab;
import fr.slipers.xsmp.feature.VocabQuiz;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Les mots d'une liste de vocabulaire (menu vanilla), page par page : ajouter, retirer, renommer la liste. */
public final class VocabWordsMenu extends Screen {

    private static final int PER_PAGE = 20;

    private final String listId;
    private final int page;

    public VocabWordsMenu(XSMPPlugin plugin, Player viewer, String listId, int page) {
        super(plugin, viewer);
        this.listId = listId;
        this.page = Math.max(0, page);
    }

    private VocabQuiz.WordList list() {
        return plugin.vocab().list(listId);
    }

    @Override
    protected String title() {
        VocabQuiz.WordList list = list();
        return "<#7fe7ff><bold>" + (list == null ? "Liste supprimée" : Text.escape(list.name()));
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
        List<String> words = list.words();
        int pages = pages(words.size(), PER_PAGE);
        int current = Math.min(page, pages - 1);
        int maxWords = quiz.maxAnswerWords();
        boolean active = listId.equals(quiz.activeListId());
        text("<gray>" + words.size() + " ligne" + (words.size() > 1 ? "s" : "") + " · <white>" + quiz.prompts(listId).size() + "</white> mots à deviner"
                        + (active ? " <dark_gray>• <green>liste utilisée" : "") + (pages > 1 ? " <dark_gray>• page " + (current + 1) + "/" + pages : ""),
                "<dark_gray>Clique sur un mot pour le retirer.");
        if (words.isEmpty()) {
            text("<dark_gray>Liste vide : ajoute des mots avec « ＋ Ajouter des mots ».");
        }
        for (String line : slice(words, current, PER_PAGE)) {
            Vocab.Entry entry = Vocab.parse(line);
            List<String> tip = new ArrayList<>();
            Icon icon;
            String label;
            if (entry == null) {
                icon = Icon.item("barrier");
                label = "<red>Ligne invalide";
                tip.add("<gray>" + Text.escape(line));
                tip.add("<dark_gray>Format attendu : anglais = français");
            } else {
                boolean tooLong = maxWords > 0 && Vocab.words(entry.english()) > maxWords;
                icon = Icon.of(tooLong ? Material.GRAY_DYE : Material.PAPER);
                label = "<#ffe08a>" + Text.escape(entry.french());
                tip.add("<dark_gray>→ <white>" + Text.escape(entry.english()));
                if (tooLong) {
                    tip.add("<dark_gray>Plus de " + maxWords + " mots : jamais demandé");
                }
            }
            tip.add("");
            tip.add("<red>▸ Clic : retirer");
            button(icon, label, tip, () -> confirm("Retirer ce mot ?", List.of("<white>" + Text.escape(line)), "<red>Retirer", () -> {
                // On retrouve la ligne (la liste a pu changer entre-temps)
                int at = list.words().indexOf(line);
                if (at >= 0) {
                    quiz.removeLine(listId, at);
                }
                new VocabWordsMenu(plugin, viewer, listId, current).done("Retiré : <white>" + Text.escape(line));
            }));
        }
        pager(current, pages, p -> new VocabWordsMenu(plugin, viewer, listId, p).open());

        button(Icon.of(Material.LIME_DYE), "<green>＋ Ajouter des mots", List.of(
                "<gray>Format : <white>anglais = français", "<dark_gray>ex : a rainbow = un arc-en-ciel", "",
                "<gray>Plusieurs d'un coup : un par ligne", "<gray>ou séparés par <white>;", "<gray>Un même mot français sur plusieurs lignes", "<gray>= plusieurs bonnes réponses."),
                () -> askText("Ajouter des mots", List.of("<gray>Un mot par ligne (ou séparés par <white>;</white>) :",
                        "<white>anglais = français", "<dark_gray>ex : a rainbow = un arc-en-ciel ; a cloud = un nuage"), "", 2000, 6, input -> {
                    int added = 0;
                    List<String> errors = new ArrayList<>();
                    for (String part : input.split("[;\\n]")) {
                        if (part.isBlank()) {
                            continue;
                        }
                        String error = quiz.addWord(listId, part);
                        if (error == null) {
                            added++;
                        } else {
                            errors.add(part.strip() + " : " + error);
                        }
                    }
                    if (added == 0 && errors.isEmpty()) {
                        return "Écris au moins un mot (anglais = français).";
                    }
                    if (added == 0) {
                        return errors.getFirst();
                    }
                    for (String e : errors) {
                        Text.send(viewer, "<prefix><red>" + Text.escape(e));
                    }
                    VocabQuiz.WordList now = list();
                    new VocabWordsMenu(plugin, viewer, listId, now == null ? 0 : pages(now.words().size(), PER_PAGE) - 1)
                            .done(added + " mot" + (added > 1 ? "s ajoutés" : " ajouté") + (errors.isEmpty() ? "." : " <gold>(" + errors.size() + " refusé(s), voir le chat)"));
                    return null;
                }));
        button(Icon.of(Material.SHEARS), "<red>Retirer un mot", List.of("<gray>Écris le mot anglais ou français", "<gray>(toutes ses lignes sont retirées)."),
                () -> askText("Retirer un mot", List.of("<gray>Mot à retirer (anglais ou français) :"), "", 100, 1, input -> {
                    if (input.isBlank()) {
                        return "Écris un mot.";
                    }
                    int removed = quiz.removeWord(listId, input.strip());
                    if (removed == 0) {
                        return "Aucun mot ne correspond à « " + input.strip() + " ».";
                    }
                    new VocabWordsMenu(plugin, viewer, listId, current).done(removed + " ligne" + (removed > 1 ? "s retirées" : " retirée") + ".");
                    return null;
                }));
        button(Icon.of(Material.NAME_TAG), "<aqua>Renommer la liste", List.of("<gray>Nom actuel : <white>" + Text.escape(list.name())),
                () -> askText("Renommer la liste", List.of("<gray>Nouveau nom de la liste :"), list.name(), 40, 1, input -> {
                    String name = input.strip();
                    if (name.isEmpty()) {
                        return "Le nom ne peut pas être vide.";
                    }
                    quiz.renameList(listId, name);
                    return null;
                }));
        if (!active) {
            button(Icon.of(Material.ENCHANTED_BOOK), "<green>Utiliser cette liste", List.of("<gray>Les prochaines questions viendront", "<gray>de cette liste."), () -> {
                if (quiz.prompts(listId).isEmpty()) {
                    fail("Cette liste n'a aucun mot à deviner.");
                    return;
                }
                quiz.setActiveList(listId);
                done("Liste utilisée pour les prochaines questions.");
            });
        }
    }
}
