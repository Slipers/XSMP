package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.duel.CustomKit;
import fr.slipers.xsmp.duel.Duels;
import fr.slipers.xsmp.duel.Kit;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Color;
import org.bukkit.Sound;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * L'atelier du kit perso, dans l'onglet Jouer : son inventaire à gauche, le catalogue ou l'objet choisi à droite. On
 * clique une case, puis un objet ; chaque changement est gardé tout de suite.
 */
final class KitWorkshop {

    private static final Color PURPLE = Color.fromRGB(0xc79bff);
    private static final Color YELLOW = Color.fromARGB(255, 255, 207, 92);
    private static final Color OFF = Color.fromRGB(0x74819c);
    private static final String[] ROMAN = {"-", "I", "II", "III", "IV", "V"};
    private static final int[] AMOUNTS = {1, 2, 3, 4, 5, 6, 8, 12, 16, 24, 32, 48, 64};
    private static final String[] ARMOR = {"Bottes", "Jambières", "Plastron", "Casque"};
    private static final String[] ARMOR_ICONS = {"i_bottes", "i_jambieres", "i_plastron", "i_casque"};

    private enum View { CATALOGUE, PIECE, KITS, MINE }

    private final WorldHub hub;
    private final Duels duels;
    private CustomKit kit;
    /** Deuxième clic sur « Supprimer » : confirmé. */
    private boolean confirmDelete;
    private View view = View.CATALOGUE;
    private CustomKit.Category tab = CustomKit.Category.WEAPONS;
    /** La case choisie. */
    private int slot;
    /** La case qu'on déplace (-1 : aucune). */
    private int moving = -1;
    /** Le kit d'avant « Vider » ou « Partir d'un kit ». */
    private CustomKit undo;

    KitWorkshop(WorldHub hub, Duels duels) {
        this.hub = hub;
        this.duels = duels;
        this.kit = duels.custom(hub.viewer.getUniqueId());
        if (kit.get(slot) != null) {
            view = View.PIECE;
        }
    }

    /** Les deux panneaux de verre : le kit à gauche, ce qu'on peut y mettre à droite. */
    private static final double LEFT_X = -0.905;
    private static final double RIGHT_X = 0.885;
    private static final double MIDDLE = -0.055;
    private static final double TALL = 1.17;
    private static final double TOP = 0.44;
    private static final double BOTTOM = -0.565;

    /** {@code banner} : le bandeau d'un défi prend la place du titre ; {@code fresh} : l'atelier vient de s'ouvrir. */
    void draw(boolean banner, boolean fresh, Runnable back, Runnable play) {
        if (!banner) {
            hub.pageTitle(0.69, "Atelier");
        }
        int first = hub.drawn();
        hub.frame(LEFT_X, MIDDLE, 1.72, TALL, 0.001, WorldHub.PANEL, PURPLE);
        String name = duels.customName(hub.viewer.getUniqueId());
        boolean mine = view == View.MINE;
        hub.hot(LEFT_X, TOP, 1.1, 0.11, mine ? WorldHub.BTN : WorldHub.DARK, mine ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER, mine ? WorldMenu.WHITE : WorldHub.FRAME,
                "<gray>Tes kits perso (" + Duels.MAX_PERSOS + " au plus) : en changer, en créer, les renommer.", () -> {
                    view = mine ? View.CATALOGUE : View.MINE;
                    moving = -1;
                    confirmDelete = false;
                    refresh();
                });
        hub.fitText(LEFT_X, TOP + 0.002, 0.02, Holo.title("<#c79bff>" + Text.escape(name)), 0.32, 0.86);
        hub.icon(LEFT_X + 0.48, TOP, mine ? "i_haut" : "i_bas", PURPLE, 0.055);
        inventory();
        if (fresh) {
            hub.appear(first, LEFT_X, MIDDLE, 0, -0.1, 0.94, 0);
        }
        first = hub.drawn();
        hub.frame(RIGHT_X, MIDDLE, 1.76, TALL, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        switch (view) {
            case CATALOGUE -> catalogue();
            case PIECE -> {
                if (kit.get(slot) == null) {
                    view = View.CATALOGUE;
                    catalogue();
                } else {
                    piece(kit.get(slot));
                }
            }
            case KITS -> kits();
            case MINE -> mine();
        }
        if (fresh) {
            hub.appear(first, RIGHT_X, MIDDLE, 0, -0.1, 0.94, 2);
        }
        hub.button(-1.21, -0.755, 0.52, 0.11, 0.225, "« Retour", "<gray>Ton kit est gardé.", back);
        hub.mainButton(RIGHT_X, -0.755, 1.1, kit.isEmpty() ? OFF : PURPLE, "Jouer avec", kit.isEmpty() ? "<gray>Mets d'abord au moins un objet." : "<gray>Choisir ce kit et continuer.", () -> {
            if (kit.isEmpty()) {
                hub.bar("Mets d'abord au moins un objet.");
            } else {
                play.run();
            }
        });
    }

    private void refresh() {
        hub.pickSound();
        hub.render();
    }

    private void changed() {
        duels.customChanged(hub.viewer);
        refresh();
    }

    // ───────────────────────────── L'inventaire ─────────────────────────────

    private static double column(double i) {
        return LEFT_X + (i - 4) * 0.175;
    }

    private void inventory() {
        for (int i = 0; i < 4; i++) {
            cell(39 - i, column(i), 0.27);
        }
        cell(Kit.OFFHAND, column(5), 0.27);
        hub.leftText(column(5) + 0.1, 0.27, 0.02, Holo.tech("<#7587a8>Seconde\nmain"), 0.15);
        for (int i = 0; i < 27; i++) {
            cell(9 + i, column(i % 9), 0.075 - i / 9 * 0.165);
        }
        hub.rect(LEFT_X, -0.347, 1.55, 0.004, 0.01, WorldHub.LINE);
        for (int i = 0; i < 9; i++) {
            cell(i, column(i), -0.44);
        }
        double y = BOTTOM - 0.015;
        hub.button(LEFT_X - (undo == null ? 0.22 : 0.42), y, 0.72, 0.09, 0.2, "Partir d'un kit", "<gray>Recopier un kit existant, pour le modifier.", () -> {
            view = View.KITS;
            moving = -1;
            refresh();
        });
        hub.button(LEFT_X + (undo == null ? 0.4 : 0.17), y, 0.4, 0.09, 0.2, "Vider", "<gray>Tout enlever (on peut annuler).", () -> {
            if (!kit.isEmpty()) {
                undo = kit.copy();
                kit.clear();
                slot = 0;
                view = View.CATALOGUE;
                moving = -1;
                changed();
            }
        });
        if (undo != null) {
            hub.button(LEFT_X + 0.6, y, 0.4, 0.09, 0.2, "Annuler", "<gray>Reprendre le kit d'avant.", () -> {
                replace(undo);
                undo = null;
                changed();
            });
        }
    }

    private static String place(int s) {
        return s == Kit.OFFHAND ? "Seconde main" : s >= 36 ? ARMOR[s - 36] : s < 9 ? "Barre, case " + (s + 1) : "Sac";
    }

    private void cell(int s, double x, double y) {
        CustomKit.Piece p = kit.get(s);
        String tip = p == null ? "<gray>" + place(s) : "<white>" + p.thing.label() + enchants(p) + "\n<gray>" + place(s);
        hub.hot(x, y, 0.16, 0.15, WorldHub.DARK, WorldHub.DARK_HOVER, moving == s ? YELLOW : slot == s ? WorldMenu.WHITE : p == null ? WorldHub.LINE : WorldHub.FRAME, tip, () -> {
            if (moving >= 0) {
                if (kit.swap(moving, s)) {
                    slot = s;
                    moving = -1;
                    changed();
                } else {
                    moving = -1;
                    hub.bar("Cet objet ne va pas à cet endroit.");
                    hub.render();
                }
                return;
            }
            slot = s;
            if (kit.get(s) != null) {
                view = View.PIECE;
            } else {
                view = View.CATALOGUE;
                if (s >= 36 && s < 40) {
                    tab = CustomKit.Category.ARMOR;
                } else if (tab == CustomKit.Category.ARMOR) {
                    tab = CustomKit.Category.WEAPONS;
                }
            }
            refresh();
        });
        if (p != null) {
            hub.item(x, y, 0.03, p.stack(), 0.1);
            if (p.amount() > 1) {
                hub.text(x + 0.04, y - 0.042, 0.12, "<white>" + p.amount(), 0.17);
            }
        } else if (s >= 36 && s < 40) {
            hub.icon(x, y, ARMOR_ICONS[s - 36], WorldHub.LINE, 0.08);
        } else if (s == Kit.OFFHAND) {
            hub.icon(x, y, "i_bouclier", WorldHub.LINE, 0.08);
        }
    }

    private static String enchants(CustomKit.Piece p) {
        StringBuilder b = new StringBuilder();
        for (String e : p.thing.enchants().keySet()) {
            if (p.level(e) > 0) {
                b.append(b.isEmpty() ? " <dark_gray>· <#c79bff>" : ", ").append(CustomKit.enchantName(e)).append(' ').append(ROMAN[p.level(e)]);
            }
        }
        return b.toString();
    }

    // ───────────────────────────── Le catalogue ─────────────────────────────

    private void catalogue() {
        CustomKit.Category[] all = CustomKit.Category.values();
        for (int i = 0; i < all.length; i++) {
            CustomKit.Category c = all[i];
            double x = RIGHT_X + (i - 2.5) * 0.28;
            boolean on = c == tab;
            hub.hot(x, TOP, 0.27, 0.1, on ? WorldHub.BTN : WorldHub.DARK, on ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER, on ? WorldMenu.WHITE : WorldHub.FRAME, null, () -> {
                if (tab != c) {
                    tab = c;
                    refresh();
                }
            });
            hub.fitText(x, TOP + 0.002, 0.02, Holo.tech((on ? "<white>" : "<gray>") + c.label), 0.2, 0.23);
        }
        List<CustomKit.Thing> things = CustomKit.things(tab);
        for (int i = 0; i < things.size(); i++) {
            CustomKit.Thing t = things.get(i);
            double x = RIGHT_X + (i % 6 - 2.5) * 0.28;
            double y = 0.265 - i / 6 * 0.2;
            boolean worn = t.slot() >= 0 && kit.get(t.slot()) != null && kit.get(t.slot()).thing == t;
            int first = hub.drawn();
            hub.hot(x, y, 0.27, 0.185, worn ? WorldHub.BTN : WorldHub.DARK, WorldHub.DARK_HOVER, worn ? PURPLE : WorldHub.LINE, "<white>" + t.label()
                    + (t.enchants().isEmpty() ? "" : "\n<gray>Enchantements au choix ensuite."), () -> pick(t));
            hub.item(x, y, 0.03, t.stack(t.def(), Map.of()), 0.125);
            hub.group(first, 1.06);
        }
        hub.fitText(RIGHT_X, BOTTOM - 0.015, 0.02, Holo.tech(moving >= 0 ? "<#ffcf5c>Clique la case où le mettre" : "<#7587a8>" + place(slot) + " : clique l'objet à y mettre"), 0.18, 1.6);
    }

    private void pick(CustomKit.Thing t) {
        moving = -1;
        int to = kit.put(slot, t);
        if (to < 0) {
            hub.bar("Plus de place : retire un objet.");
            return;
        }
        undo = null;
        hub.sound(Sound.ITEM_ARMOR_EQUIP_GENERIC, 0.5f, 1.4f);
        if (!t.enchants().isEmpty()) {
            slot = to;
            view = View.PIECE;
        } else {
            // On enchaîne : la case libre suivante
            int next = to < 36 ? kit.nextFree(to + 1) : to;
            slot = next < 0 ? to : next;
            view = View.CATALOGUE;
        }
        changed();
    }

    // ───────────────────────────── Un objet ─────────────────────────────

    private void piece(CustomKit.Piece p) {
        double ix = RIGHT_X - 0.66;
        hub.sprite(ix, 0.34, 0.008, "lueur", PURPLE, 1.1);
        TextDisplay ring = hub.sprite(ix, 0.34, 0.01, "anneau_fin", PURPLE, 0.62);
        hub.spin(ring, ix, 0.34, "anneau_fin", 0.62, 24, 20);
        hub.item(ix, 0.34, 0.03, p.stack(), 0.16);
        hub.leftFit(ix + 0.22, 0.375, 0.02, Holo.title("<white>" + p.thing.label()), 0.34, 1.2);
        hub.leftText(ix + 0.22, 0.29, 0.02, Holo.tech("<#7587a8>" + place(slot)), 0.18);
        double y = 0.115;
        if (p.thing.max() > 1) {
            row(y, "Quantité", "<white>" + p.amount(), null, () -> kit.amount(slot, step(p.amount(), -1)), () -> kit.amount(slot, step(p.amount(), 1)),
                    () -> kit.amount(slot, p.thing.max()));
            y -= ROW;
        }
        for (Map.Entry<String, Integer> e : p.thing.enchants().entrySet()) {
            String k = e.getKey();
            int l = p.level(k);
            row(y, CustomKit.enchantName(k), (l == 0 ? "<#5a6b8c>" : "<#c79bff>") + ROMAN[l], "<#c79bff>" + "//".repeat(l) + "<#3b4a69>" + "//".repeat(e.getValue() - l), () -> kit.level(slot, k, l - 1), () -> kit.level(slot, k, l + 1),
                    () -> kit.level(slot, k, e.getValue()));
            y -= ROW;
        }
        if (p.thing.max() == 1 && p.thing.enchants().isEmpty()) {
            hub.fitText(RIGHT_X, -0.1, 0.02, Holo.tech("<gray>Rien à régler pour cet objet"), 0.2, 1.5);
        }
        double by = BOTTOM - 0.015;
        if (moving >= 0) {
            hub.fitText(RIGHT_X, by, 0.02, Holo.tech("<#ffcf5c>Clique la case où le mettre"), 0.24, 1.5);
            return;
        }
        hub.button(RIGHT_X - 0.53, by, 0.5, 0.09, 0.2, "Changer", "<gray>Mettre un autre objet dans cette case.", () -> {
            view = View.CATALOGUE;
            tab = p.thing.category();
            refresh();
        });
        hub.button(RIGHT_X, by, 0.5, 0.09, 0.2, "Déplacer", "<gray>Puis clique la case où le mettre.", () -> {
            moving = slot;
            refresh();
        });
        hub.button(RIGHT_X + 0.53, by, 0.5, 0.09, 0.2, "Retirer", "<gray>Vider cette case.", () -> {
            kit.clear(slot);
            view = View.CATALOGUE;
            changed();
        });
    }

    private static final double ROW = 0.108;

    private static int step(int amount, int way) {
        if (way > 0) {
            for (int a : AMOUNTS) {
                if (a > amount) {
                    return a;
                }
            }
            return amount;
        }
        for (int i = AMOUNTS.length - 1; i >= 0; i--) {
            if (AMOUNTS[i] < amount) {
                return AMOUNTS[i];
            }
        }
        return amount;
    }

    /** Une ligne à régler : son nom, ses crans, sa valeur, moins, plus et le maximum. */
    private void row(double y, String label, String value, String meter, Runnable less, Runnable more, Runnable max) {
        hub.bar(RIGHT_X, y, 1.62, 0.096, 0.006, "info", WorldHub.DARK, PURPLE);
        hub.leftFit(RIGHT_X - 0.76, y + 0.002, 0.02, Holo.tech("<gray>" + label), 0.2, 0.66);
        if (meter != null) {
            hub.rightText(RIGHT_X + 0.24, y, 0.02, Holo.title(meter), 0.2);
        }
        hub.text(RIGHT_X + 0.3, y + 0.001, 0.02, Holo.title(value), 0.28);
        hub.iconButton(RIGHT_X + 0.42, y, 0.078, "i_moins", "<gray>Moins", () -> {
            less.run();
            changed();
        });
        hub.iconButton(RIGHT_X + 0.52, y, 0.078, "i_plus", "<gray>Plus", () -> {
            more.run();
            changed();
        });
        hub.button(RIGHT_X + 0.68, y, 0.19, 0.078, 0.18, "Max", "<gray>Au maximum", () -> {
            max.run();
            changed();
        });
    }

    // ───────────────────────────── Partir d'un kit ─────────────────────────────

    private void replace(CustomKit from) {
        kit.copyFrom(from);
        moving = -1;
        slot = 0;
        view = kit.get(0) != null ? View.PIECE : View.CATALOGUE;
    }

    // ───────────────────────────── Mes kits ─────────────────────────────

    /** Ses kits perso : en choisir un, en créer un, renommer ou supprimer le choisi. */
    private void mine() {
        java.util.UUID me = hub.viewer.getUniqueId();
        List<String> names = duels.customNames(me);
        int chosen = duels.customChosen(me);
        hub.text(RIGHT_X, TOP, 0.02, Holo.title("<white>Tes kits perso"), 0.36);
        for (int i = 0; i < names.size(); i++) {
            int index = i;
            boolean on = i == chosen;
            double y = 0.27 - i * 0.125;
            hub.hot(RIGHT_X, y, 1.3, 0.11, on ? WorldHub.BTN : WorldHub.DARK, on ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER,
                    on ? WorldMenu.WHITE : WorldHub.FRAME, on ? "<gray>Le kit des défis et de Training." : "<gray>Prendre ce kit.", () -> {
                        if (index != duels.customChosen(me)) {
                            duels.chooseCustom(hub.viewer, index);
                            switchTo();
                            refresh();
                        }
                    });
            hub.icon(RIGHT_X - 0.57, y, on ? "i_coche" : "i_enclume", on ? PURPLE : WorldHub.OFF_TINT, 0.06);
            hub.leftFit(RIGHT_X - 0.5, y + 0.002, 0.02, Holo.tech((on ? "<white>" : "<gray>") + Text.escape(names.get(i))), 0.22, 0.8);
            if (duels.customEmpty(me, i)) {
                hub.rightText(RIGHT_X + 0.6, y + 0.002, 0.02, Holo.tech("<#5a6b8c>vide"), 0.18);
            }
        }
        double y = 0.27 - names.size() * 0.125 - 0.03;
        hub.kitField(RIGHT_X, y, 1.3, names.get(chosen), "Nom du kit", text -> {
            String error = duels.renameCustom(hub.viewer, text);
            if (error != null) {
                hub.bar(error);
            }
        });
        double ay = BOTTOM - 0.015;
        boolean room = names.size() < Duels.MAX_PERSOS;
        if (room) {
            hub.button(RIGHT_X - 0.33, ay, 0.62, 0.09, 0.2, "Nouveau kit", "<gray>Un kit vide, choisi tout de suite.", () -> {
                String error = duels.newCustom(hub.viewer);
                if (error != null) {
                    hub.bar(error);
                    hub.render();
                    return;
                }
                switchTo();
                view = View.CATALOGUE;
                refresh();
            });
        }
        hub.button(RIGHT_X + (room ? 0.33 : 0), ay, 0.62, 0.09, 0.2, confirmDelete ? "<#ff8a96>Confirmer ?" : "Supprimer",
                confirmDelete ? "<red>Le kit « " + Text.escape(names.get(chosen)) + " » sera perdu." : "<gray>Supprimer le kit choisi.", () -> {
                    if (!confirmDelete) {
                        confirmDelete = true;
                        hub.render();
                        return;
                    }
                    confirmDelete = false;
                    duels.deleteCustom(hub.viewer);
                    switchTo();
                    hub.sound(Sound.ENTITY_ITEM_BREAK, 0.5f, 1.2f);
                    hub.render();
                });
    }

    /** Un autre kit est choisi : l'atelier l'ouvre. */
    private void switchTo() {
        kit = duels.custom(hub.viewer.getUniqueId());
        undo = null;
        moving = -1;
        slot = 0;
        confirmDelete = false;
    }

    private void kits() {
        hub.text(RIGHT_X, TOP, 0.02, Holo.title("<white>Partir de quel kit ?"), 0.36);
        List<Kit> list = new java.util.ArrayList<>(Kit.playable().stream().filter(Kit::editable).toList());
        list.sort(java.util.Comparator.comparing((Kit k) -> k.group));
        for (int i = 0; i < list.size(); i++) {
            Kit k = list.get(i);
            int inRow = Math.min(6, list.size() - i / 6 * 6);
            double x = RIGHT_X + (i % 6 - (inRow - 1) / 2.0) * 0.28;
            double y = 0.15 - i / 6 * 0.36;
            Color c = Color.fromRGB(Integer.parseInt(k.color().substring(1), 16));
            int first = hub.drawn();
            hub.hot(x, y, 0.265, 0.34, WorldHub.DARK, WorldHub.DARK_HOVER, c, "<gray>Recopier le kit " + k.colored() + "<gray>.", () -> {
                undo = kit.isEmpty() ? null : kit.copy();
                replace(CustomKit.from(k.contents(0)));
                hub.sound(Sound.ITEM_ARMOR_EQUIP_GENERIC, 0.6f, 1f);
                changed();
            });
            hub.sprite(x, y + 0.045, 0.012, "lueur", c, 0.75);
            hub.item(x, y + 0.045, 0.03, new ItemStack(k.icon), 0.13);
            hub.fitText(x, y - 0.105, 0.02, Holo.tech("<white>" + DuelPage.twoLines(k.label)), 0.17, 0.235);
            hub.group(first, 1.05);
        }
        hub.button(RIGHT_X, BOTTOM - 0.015, 0.8, 0.09, 0.2, "Retour aux objets", null, () -> {
            view = kit.get(slot) != null ? View.PIECE : View.CATALOGUE;
            refresh();
        });
    }
}
