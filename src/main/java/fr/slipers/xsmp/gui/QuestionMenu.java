package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Question;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.WritableBookMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Réglage d'une question : texte, type, réponses acceptées, longueur, livre du règlement.
 */
public final class QuestionMenu extends Menu {

    private static final int MAX_CHOICES = 6;
    private static final int MAX_PAGES = 50;

    private final Question question;
    private boolean confirmDelete;
    private boolean confirmClear;

    public QuestionMenu(XSMPPlugin plugin, Player viewer, Question question) {
        super(plugin, viewer);
        this.question = question;
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<" + ApplicationManager.PINK + "><bold>Question " + number() + "</bold></" + ApplicationManager.PINK + "> <dark_gray>• " + question.type().label();
    }

    @Override
    protected Menu copy() {
        return new QuestionMenu(plugin, viewer, question);
    }

    private int number() {
        return plugin.applications().questions().indexOf(question) + 1;
    }

    private void save() {
        plugin.applications().saveForm();
        refresh();
    }

    @Override
    protected void build() {
        set(4, Items.glow(Items.item(FormMenu.icon(question.type()), "<" + ApplicationManager.PINK + "><bold>Question " + number(), FormMenu.summary(question))));

        // ── Texte ──
        List<String> textLore = new ArrayList<>();
        for (String line : ApplicationManager.wrap(question.text(), 38)) {
            textLore.add("<white>" + Text.escape(line));
        }
        textLore.add("");
        textLore.add("<yellow>▸ Clic pour réécrire la question");
        set(19, Items.item(Material.OAK_SIGN, "<white><bold>Texte de la question", textLore),
                click -> ask("<white>Nouveau texte de la question :", input -> {
                    question.text(input.trim());
                    plugin.applications().saveForm();
                }));

        // ── Type ──
        List<String> typeLore = new ArrayList<>();
        for (Question.Type t : Question.Type.values()) {
            boolean current = t == question.type();
            typeLore.add((current ? "<white>▶ " : "<dark_gray>  ") + t.label() + (current ? " <white>◀" : ""));
            if (current) {
                typeLore.add("<gray>    " + t.description());
            }
        }
        typeLore.add("");
        typeLore.add("<yellow>▸ Clic : type suivant");
        set(21, Items.item(FormMenu.icon(question.type()), "<gold><bold>Type : " + question.type().label(), typeLore), click -> {
            question.type(question.type().next());
            if (question.type() == Question.Type.CHOICE && question.choices().isEmpty()) {
                question.choices().addAll(List.of("Choix A", "Choix B"));
            }
            if (question.type() == Question.Type.RULES && question.pages().isEmpty()) {
                question.pages().add("<bold>Règlement</bold>\n\n1. Respecte les autres joueurs.\n2. Pas de triche.\n3. Pas de grief.");
            }
            save();
        });

        // ── Aperçu ──
        set(23, Items.item(Material.SPYGLASS, "<" + ApplicationManager.BLUE + "><bold>Aperçu",
                        question.type() == Question.Type.RULES ? "<gray>Ouvre le livre du règlement." : "<gray>Affiche la question dans le chat", question.type() == Question.Type.RULES ? "" : "<gray>comme le candidat la voit.", "",
                        "<yellow>▸ Clic"),
                click -> {
                    if (question.type() == Question.Type.RULES) {
                        closeLater();
                        org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> viewer.openBook(plugin.applications().rulesBook(question)));
                    } else {
                        closeLater();
                        plugin.applications().preview(viewer);
                    }
                });

        // ── Selon le type ──
        switch (question.type()) {
            case TEXT -> buildText();
            case YES_NO -> buildYesNo();
            case CHOICE -> buildChoices();
            case RULES -> buildRules();
        }

        // ── Bas ──
        set(45, Items.item(Material.ARROW, "<gray>◀ Retour au formulaire"), click -> navigate(new FormMenu(plugin, viewer)));
        if (confirmDelete) {
            set(49, Items.glow(Items.item(Material.TNT, "<red><bold>Confirmer la suppression ?", "", "<red>▸ Clic pour supprimer la question")), click -> {
                if (plugin.applications().switchedOn() && plugin.applications().questions().size() <= 1) {
                    confirmDelete = false;
                    playError();
                    Text.send(viewer, "<prefix><red>C'est la dernière question : désactive d'abord les candidatures.");
                    refresh();
                    return;
                }
                plugin.applications().questions().remove(question);
                plugin.applications().saveForm();
                Text.send(viewer, "<prefix><gray>Question supprimée.");
                navigate(new FormMenu(plugin, viewer));
            });
        } else {
            set(49, Items.item(Material.LAVA_BUCKET, "<red><bold>Supprimer la question", "", "<yellow>▸ Clic"), click -> {
                confirmDelete = true;
                refresh();
            });
        }
        set(53, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }

    // ───────────────────────────── Réponse libre ─────────────────────────────

    private void buildText() {
        numberSetting(29, Material.STRING, "<white><bold>Longueur minimale", question.minLength(), 0, question.maxLength(), 1, 5,
                "Réponse plus courte = le candidat", "doit la réécrire.", question::minLength);
        set(31, Items.item(Material.PAPER, "<" + ApplicationManager.BLUE + "><bold>Saisie",
                "<gray>Le candidat clique sur <" + ApplicationManager.GREEN + ">[✎ Réponse]</" + ApplicationManager.GREEN + "> <gray>dans le chat :",
                "<gray>une fenêtre de saisie s'ouvre, il écrit", "<gray>sa réponse et valide.", "",
                "<gray>Une saisie fait <white>" + Question.INPUT_LIMIT + " caractères</white> <gray>maximum (limite",
                "<gray>de Minecraft) : au-delà, il ajoute une suite", "<gray>avec <" + ApplicationManager.BLUE + ">[+ Continuer ma réponse]</" + ApplicationManager.BLUE + ">."));
        numberSetting(33, Material.WRITABLE_BOOK, "<white><bold>Longueur maximale", question.maxLength(), Math.max(1, question.minLength()), Question.INPUT_LIMIT * 5, 10, 50,
                "Jusqu'à " + Question.INPUT_LIMIT * 5 + " caractères", "(en plusieurs saisies).", question::maxLength);
    }

    private interface IntSetter {
        void set(int value);
    }

    private void numberSetting(int slot, Material icon, String name, int value, int min, int max, int step, int bigStep,
                               String line1, String line2, IntSetter setter) {
        List<String> lore = List.of("<gray>" + line1, "<gray>" + line2, "", "<gray>Valeur : <white><bold>" + value + " caractère" + (value > 1 ? "s" : ""),
                "<yellow>▸ Clic gauche : +" + step + " <dark_gray>• <yellow>Clic droit : -" + step,
                "<yellow>▸ Maj + clic : ±" + bigStep);
        set(slot, Items.amount(Items.item(icon, name, lore), Math.max(1, Math.min(64, value))), click -> {
            int delta = click.isShiftClick() ? bigStep : step;
            int next = Math.max(min, Math.min(max, value + (click.isRightClick() ? -delta : delta)));
            if (next == value) {
                playError();
                return;
            }
            setter.set(next);
            save();
        });
    }

    // ───────────────────────────── Oui / Non ─────────────────────────────

    private void buildYesNo() {
        TreeSet<Integer> accepted = question.accepted();
        int expected = accepted.size() == 1 ? accepted.first() : -1;
        List<String> lore = new ArrayList<>();
        lore.add("<gray>Si le candidat donne l'autre réponse,");
        lore.add("<gray>sa candidature est <red>refusée automatiquement</red><gray>");
        lore.add("<gray>(il est prévenu avant d'envoyer).");
        lore.add("");
        lore.add((expected == -1 ? "<white>▶ " : "<dark_gray>  ") + "Peu importe");
        lore.add((expected == 0 ? "<white>▶ " : "<dark_gray>  ") + "<green>Oui obligatoire");
        lore.add((expected == 1 ? "<white>▶ " : "<dark_gray>  ") + "<red>Non obligatoire");
        lore.add("");
        lore.add("<yellow>▸ Clic : changer");
        Material icon = expected == -1 ? Material.GRAY_DYE : expected == 0 ? Material.LIME_DYE : Material.RED_DYE;
        String name = expected == -1 ? "<white><bold>Réponse attendue : aucune" : expected == 0 ? "<green><bold>Réponse attendue : Oui" : "<red><bold>Réponse attendue : Non";
        set(31, Items.item(icon, name, lore), click -> {
            accepted.clear();
            if (expected == -1) {
                accepted.add(0);
            } else if (expected == 0) {
                accepted.add(1);
            }
            save();
        });
    }

    // ───────────────────────────── Choix multiple ─────────────────────────────

    private void buildChoices() {
        List<String> choices = question.choices();
        TreeSet<Integer> accepted = question.accepted();
        set(27, Items.item(Material.BOOK, "<white><bold>Choix proposés",
                "<gray>Un bouton par choix dans le chat.", "", "<green>✔</green> <gray>accepté  <red>✖</red> <gray>refus automatique",
                "<dark_gray>Si tout est ✔, toute réponse convient."));
        for (int i = 0; i < Math.min(MAX_CHOICES, choices.size()); i++) {
            int index = i;
            boolean ok = question.acceptable(i);
            List<String> lore = new ArrayList<>();
            lore.add(ok ? "<green>✔ Réponse acceptée" : "<red>✖ Refus automatique");
            lore.add("");
            lore.add("<yellow>▸ Clic gauche : " + (ok ? "rendre éliminatoire" : "accepter"));
            lore.add("<yellow>▸ Clic droit : renommer");
            lore.add("<yellow>▸ Maj + clic droit : retirer");
            var item = Items.item(ok ? Material.LIME_STAINED_GLASS : Material.RED_STAINED_GLASS,
                    (ok ? "<green>" : "<red>") + "<bold>" + Question.letter(i) + " · " + Text.escape(choices.get(i)), lore);
            set(28 + i, ok ? item : Items.glow(item), click -> {
                if (click.isShiftClick() && click.isRightClick()) {
                    if (choices.size() <= 2) {
                        Text.send(viewer, "<prefix><red>Il faut au moins 2 choix.");
                        playError();
                        return;
                    }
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
                } else if (click.isRightClick()) {
                    ask("<white>Nouveau texte du choix " + Question.letter(index) + " ? <gray>(30 caractères max)", input -> {
                        String value = input.trim();
                        if (value.isEmpty() || value.length() > 30) {
                            Text.send(viewer, "<prefix><red>1 à 30 caractères.");
                            return;
                        }
                        choices.set(index, value);
                        plugin.applications().saveForm();
                    });
                } else {
                    if (ok) {
                        if (accepted.isEmpty()) {
                            for (int c = 0; c < choices.size(); c++) {
                                accepted.add(c);
                            }
                        }
                        accepted.remove(index);
                        if (accepted.isEmpty()) {
                            Text.send(viewer, "<prefix><red>Au moins un choix doit être accepté.");
                            accepted.clear();
                            playError();
                            return;
                        }
                    } else {
                        accepted.add(index);
                    }
                    normalize();
                    save();
                }
            });
        }
        if (choices.size() < MAX_CHOICES) {
            set(34, Items.item(Material.LIME_DYE, "<green><bold>+ Ajouter un choix", "<gray>Jusqu'à " + MAX_CHOICES + " choix.", "", "<yellow>▸ Clic"),
                    click -> ask("<white>Texte du nouveau choix ? <gray>(30 caractères max)", input -> {
                        String value = input.trim();
                        if (value.isEmpty() || value.length() > 30) {
                            Text.send(viewer, "<prefix><red>1 à 30 caractères.");
                            return;
                        }
                        boolean allAccepted = accepted.isEmpty();
                        choices.add(value);
                        if (!allAccepted) {
                            accepted.add(choices.size() - 1);
                        }
                        plugin.applications().saveForm();
                    }));
        }
    }

    /** Tous les choix acceptés = aucune restriction (liste vide). */
    private void normalize() {
        if (question.accepted().size() >= question.choices().size()) {
            question.accepted().clear();
        }
    }

    // ───────────────────────────── Règlement ─────────────────────────────

    private void buildRules() {
        List<String> pages = question.pages();
        List<String> info = new ArrayList<>();
        info.add("<gray>Le candidat lit le livre jusqu'au bout :");
        info.add("<gray>la dernière page propose <dark_green>J'accepte</dark_green> <gray>/ <dark_red>Je refuse</dark_red><gray>.");
        info.add("<gray>S'il refuse, il est déconnecté et devra");
        info.add("<gray>refaire le formulaire.");
        info.add("");
        info.add("<gray>Pages : <white>" + pages.size());
        for (int i = 0; i < Math.min(4, pages.size()); i++) {
            String plain = Text.plain(Text.mm(pages.get(i).replace("\\n", " "))).replace('\n', ' ');
            info.add("<dark_gray>  " + (i + 1) + ". " + Text.escape(plain.length() > 32 ? plain.substring(0, 32) + "…" : plain));
        }
        set(28, Items.item(Material.WRITTEN_BOOK, "<gold><bold>Règlement", info));

        set(30, Items.item(Material.WRITABLE_BOOK, "<" + ApplicationManager.GREEN + "><bold>Importer le livre en main",
                        "<gray>Écris ton règlement dans un livre", "<gray>(livre et plume ou livre signé), prends-le", "<gray>en main et clique ici : ses pages", "<gray>remplacent le règlement actuel.", "",
                        "<yellow>▸ Clic"),
                click -> importBook());
        set(32, Items.item(Material.FEATHER, "<" + ApplicationManager.BLUE + "><bold>+ Ajouter une page",
                        "<gray>Écris la page dans le chat.", "<gray>Retour à la ligne : <white>\\n", "<gray>Couleurs MiniMessage acceptées.", "",
                        "<yellow>▸ Clic"),
                click -> {
                    if (pages.size() >= MAX_PAGES) {
                        playError();
                        return;
                    }
                    ask("<white>Texte de la page " + (pages.size() + 1) + " ? <gray>(\\n pour aller à la ligne)", input -> {
                        pages.add(input.trim());
                        plugin.applications().saveForm();
                    });
                });
        if (confirmClear) {
            set(34, Items.glow(Items.item(Material.TNT, "<red><bold>Confirmer ?", "<gray>Efface toutes les pages.", "", "<red>▸ Clic pour confirmer")), click -> {
                pages.clear();
                confirmClear = false;
                save();
            });
        } else {
            set(34, Items.item(Material.SPONGE, "<red><bold>Effacer les pages", "<gray>Retire la dernière page (clic droit)", "<gray>ou toutes les pages (clic gauche).", "", "<yellow>▸ Clic"),
                    click -> {
                        if (click.isRightClick()) {
                            if (!pages.isEmpty()) {
                                pages.removeLast();
                                save();
                            }
                            return;
                        }
                        confirmClear = true;
                        refresh();
                    });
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
            Text.send(viewer, "<prefix><red>Prends un livre (livre et plume ou livre signé) en main.");
            playError();
            return;
        }
        pages.removeIf(String::isBlank);
        if (pages.isEmpty()) {
            Text.send(viewer, "<prefix><red>Ce livre est vide.");
            playError();
            return;
        }
        question.pages().clear();
        question.pages().addAll(pages.subList(0, Math.min(MAX_PAGES, pages.size())));
        Text.send(viewer, "<prefix><green>Règlement importé : <white>" + question.pages().size() + " page(s)</white>.");
        playSuccess();
        save();
    }
}
