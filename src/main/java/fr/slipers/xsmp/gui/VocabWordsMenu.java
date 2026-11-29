package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Vocab;
import fr.slipers.xsmp.feature.VocabQuiz;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Les mots d'une liste de vocabulaire, page par page : ajouter, retirer, renommer la liste.
 */
public final class VocabWordsMenu extends Menu {

    private static final int PER_PAGE = 45;

    private final String listId;
    private final int page;

    public VocabWordsMenu(XSMPPlugin plugin, Player viewer, String listId, int page) {
        super(plugin, viewer);
        this.listId = listId;
        this.page = Math.max(0, page);
    }

    @Override
    protected int rows() {
        return 6;
    }

    private VocabQuiz.WordList list() {
        return plugin.vocab().list(listId);
    }

    private int pages(VocabQuiz.WordList list) {
        return Math.max(1, (list.words().size() + PER_PAGE - 1) / PER_PAGE);
    }

    @Override
    protected String title() {
        VocabQuiz.WordList list = list();
        if (list == null) {
            return "<dark_gray>Liste supprimée";
        }
        return "<dark_gray>" + Text.escape(list.name()) + " (" + (Math.min(page, pages(list) - 1) + 1) + "/" + pages(list) + ")";
    }

    private void reopen(int toPage) {
        new VocabWordsMenu(plugin, viewer, listId, toPage).open();
    }

    @Override
    protected void build() {
        VocabQuiz quiz = plugin.vocab();
        VocabQuiz.WordList list = list();
        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new VocabMenu(plugin, viewer)));
        set(53, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
        if (list == null) {
            return;
        }
        int pages = pages(list);
        int current = Math.min(page, pages - 1);
        int maxWords = quiz.maxAnswerWords();
        List<String> words = list.words();
        for (int i = 0; i < PER_PAGE; i++) {
            int index = current * PER_PAGE + i;
            if (index >= words.size()) {
                break;
            }
            String line = words.get(index);
            Vocab.Entry entry = Vocab.parse(line);
            List<String> lore = new ArrayList<>();
            Material icon;
            String name;
            if (entry == null) {
                icon = Material.BARRIER;
                name = "<red>Ligne invalide";
                lore.add("<gray>" + Text.escape(line));
                lore.add("<dark_gray>Format attendu : anglais = français");
            } else {
                boolean tooLong = maxWords > 0 && Vocab.words(entry.english()) > maxWords;
                icon = tooLong ? Material.GRAY_DYE : Material.PAPER;
                name = "<#ffe08a>" + Text.escape(entry.french());
                lore.add("<dark_gray>→ <white>" + Text.escape(entry.english()));
                if (tooLong) {
                    lore.add("<dark_gray>Plus de " + maxWords + " mots : jamais demandé");
                }
            }
            lore.add("");
            lore.add("<red>▸ Maj + clic droit : retirer");
            set(i, Items.item(icon, name, lore), click -> {
                if (!click.isShiftClick() || !click.isRightClick()) {
                    return;
                }
                // On retrouve la ligne (la liste a pu changer entre-temps)
                int at = list.words().indexOf(line);
                if (at >= 0) {
                    quiz.removeLine(listId, at);
                    Text.send(viewer, "<prefix><gray>Retiré : <white>" + Text.escape(line));
                }
                refresh();
            });
        }
        if (words.isEmpty()) {
            set(22, Items.item(Material.GLASS_BOTTLE, "<gray>Liste vide", "<gray>Ajoute des mots avec le bouton", "<green>+ Ajouter des mots</green> <gray>en bas."));
        }

        boolean active = listId.equals(quiz.activeListId());
        set(46, Items.item(Material.NAME_TAG, "<aqua><bold>Renommer la liste", "<gray>Nom actuel : <white>" + Text.escape(list.name()), "", "<yellow>▸ Clic"),
                click -> plugin.prompts().ask(viewer, "<white>Nouveau nom de la liste ?", input -> {
                    String name = input.trim();
                    if (name.isEmpty() || name.length() > 40) {
                        Text.send(viewer, "<prefix><red>Nom invalide (1 à 40 caractères).");
                    } else {
                        quiz.renameList(listId, name);
                    }
                    reopen(current);
                }, () -> reopen(current)));
        if (current > 0) {
            set(48, Items.item(Material.SPECTRAL_ARROW, "<gray>◀ Page " + current), click -> navigate(new VocabWordsMenu(plugin, viewer, listId, current - 1)));
        }
        set(49, Items.item(Material.LIME_DYE, "<green><bold>+ Ajouter des mots",
                "<gray>Écris dans le chat :", "<white>anglais = français", "<dark_gray>ex : a rainbow = un arc-en-ciel", "",
                "<gray>Plusieurs d'un coup : sépare-les par <white>;", "<gray>Un même mot français sur plusieurs lignes", "<gray>= plusieurs bonnes réponses.", "", "<yellow>▸ Clic"),
                click -> plugin.prompts().ask(viewer, "<white>Mot(s) à ajouter : <aqua>anglais = français</aqua> <gray>(ex : a rainbow = un arc-en-ciel ; a cloud = un nuage)", input -> {
                    int added = 0;
                    for (String part : input.split(";")) {
                        if (part.isBlank()) {
                            continue;
                        }
                        String error = quiz.addWord(listId, part);
                        if (error == null) {
                            added++;
                        } else {
                            Text.send(viewer, "<prefix><red>" + Text.escape(part.trim()) + " : " + Text.escape(error));
                        }
                    }
                    if (added > 0) {
                        Text.send(viewer, "<prefix><green>" + added + " mot" + (added > 1 ? "s ajoutés" : " ajouté") + " à la liste.");
                    }
                    VocabQuiz.WordList now = list();
                    reopen(now == null ? 0 : pages(now) - 1);
                }, () -> reopen(current)));
        if (current < pages - 1) {
            set(50, Items.item(Material.SPECTRAL_ARROW, "<gray>Page " + (current + 2) + " ▶"), click -> navigate(new VocabWordsMenu(plugin, viewer, listId, current + 1)));
        }
        set(51, Items.item(Material.SHEARS, "<red><bold>Retirer un mot",
                "<gray>Écris le mot anglais ou français", "<gray>dans le chat (toutes ses lignes", "<gray>sont retirées).", "", "<yellow>▸ Clic"),
                click -> plugin.prompts().ask(viewer, "<white>Mot à retirer ? <gray>(anglais ou français)", input -> {
                    int removed = quiz.removeWord(listId, input);
                    Text.send(viewer, removed > 0 ? "<prefix><gray>" + removed + " ligne" + (removed > 1 ? "s retirées" : " retirée") + "."
                            : "<prefix><red>Aucun mot ne correspond à <white>" + Text.escape(input) + "</white>.");
                    reopen(current);
                }, () -> reopen(current)));
        if (!active) {
            set(52, Items.item(Material.ENCHANTED_BOOK, "<green><bold>Utiliser cette liste", "<gray>Les prochaines questions viendront", "<gray>de cette liste.", "", "<yellow>▸ Clic"),
                    click -> {
                        if (quiz.prompts(listId).isEmpty()) {
                            playError();
                            Text.send(viewer, "<prefix><red>Cette liste n'a aucun mot à deviner.");
                            return;
                        }
                        quiz.setActiveList(listId);
                        playSuccess();
                        refresh();
                    });
        } else {
            set(52, Items.glow(Items.item(Material.ENCHANTED_BOOK, "<green><bold>✔ Liste utilisée")));
        }
    }
}
