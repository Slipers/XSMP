package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.duel.CustomKit;
import fr.slipers.xsmp.duel.Duels;
import fr.slipers.xsmp.duel.Kit;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Color;
import org.bukkit.Sound;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * L'atelier du kit perso, dans l'onglet Jouer : son inventaire à gauche, le catalogue ou l'objet choisi à droite. On
 * clique une case, puis un objet ; chaque changement est gardé tout de suite.
 */
final class KitWorkshop {

    private static final Color PURPLE = Color.fromARGB(255, 160, 110, 224);
    private static final Color YELLOW = Color.fromARGB(255, 255, 207, 92);
    private static final String[] ROMAN = {"-", "I", "II", "III", "IV", "V"};
    private static final int[] AMOUNTS = {1, 2, 3, 4, 5, 6, 8, 12, 16, 24, 32, 48, 64};
    private static final String[] ARMOR = {"Bottes", "Jambières", "Plastron", "Casque"};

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

    void draw(Runnable back, Runnable play) {
        double half = (WorldMenu.WIDTH - 0.2) / 2;
        hub.button(-half + 0.3, 0.5, 0.44, "◀ Retour", "<gray>Ton kit est gardé.", back);
        String name = duels.customName(hub.viewer.getUniqueId());
        hub.button(0, 0.5, 0.7, "<#c79bff>" + Text.escape(name) + " <gray>▾",
                "<gray>Tes kits perso (" + Duels.MAX_PERSOS + " au plus) : en changer, en créer, les renommer.", () -> {
                    view = view == View.MINE ? View.CATALOGUE : View.MINE;
                    moving = -1;
                    confirmDelete = false;
                    refresh();
                });
        hub.button(half - 0.36, 0.5, 0.56, "Jouer avec ▶", "<gray>Choisir ce kit et continuer.", () -> {
            if (kit.isEmpty()) {
                hub.bar("Mets d'abord au moins un objet.");
            } else {
                play.run();
            }
        });
        inventory();
        hub.separator(-0.05, 0.4, -0.76);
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
        return -1.58 + i * 0.17;
    }

    private void inventory() {
        hub.text(column(1.5), 0.395, 0.02, "<dark_gray>Armure", 0.15);
        hub.text(column(5.5), 0.395, 0.02, "<dark_gray>Seconde main", 0.15);
        for (int i = 0; i < 4; i++) {
            cell(39 - i, column(i), 0.28);
        }
        cell(Kit.OFFHAND, column(5.5), 0.28);
        for (int i = 0; i < 27; i++) {
            cell(9 + i, column(i % 9), 0.07 - i / 9 * 0.17);
        }
        for (int i = 0; i < 9; i++) {
            cell(i, column(i), -0.48);
        }
        hub.button(-1.28, -0.68, 0.72, "Partir d'un kit", "<gray>Recopier un kit existant, pour le modifier.", () -> {
            view = View.KITS;
            moving = -1;
            refresh();
        });
        hub.button(-0.72, -0.68, 0.32, "Vider", "<gray>Tout enlever (on peut annuler).", () -> {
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
            hub.button(-0.34, -0.68, 0.36, "Annuler", "<gray>Reprendre le kit d'avant.", () -> {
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
        hub.hot(x, y, 0.15, 0.15, WorldHub.DARK, WorldHub.DARK_HOVER, moving == s ? YELLOW : slot == s ? WorldMenu.WHITE : WorldHub.FRAME, tip, () -> {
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
            hub.fitText(x, y, 0.02, "<dark_gray>" + ARMOR[s - 36], 0.13, 0.13);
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
            double x = 0.84 + (i - 2.5) * 0.28;
            boolean on = c == tab;
            hub.hot(x, 0.33, 0.265, WorldHub.BH, on ? WorldHub.BTN : WorldHub.DARK, on ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER,
                    on ? WorldMenu.WHITE : WorldHub.FRAME, null, () -> {
                        if (tab != c) {
                            tab = c;
                            refresh();
                        }
                    });
            hub.fitText(x, 0.333, 0.02, (on ? "<white>" : "<gray>") + c.label, 0.2, 0.24);
        }
        List<CustomKit.Thing> things = CustomKit.things(tab);
        for (int i = 0; i < things.size(); i++) {
            CustomKit.Thing t = things.get(i);
            double x = 0.84 + (i % 6 - 2.5) * 0.28;
            double y = 0.14 - i / 6 * 0.225;
            boolean worn = t.slot() >= 0 && kit.get(t.slot()) != null && kit.get(t.slot()).thing == t;
            hub.hot(x, y, 0.26, 0.2, WorldHub.DARK, WorldHub.DARK_HOVER, worn ? PURPLE : WorldHub.FRAME, "<white>" + t.label()
                    + (t.enchants().isEmpty() ? "" : "\n<gray>Enchantements au choix ensuite."), () -> pick(t));
            hub.item(x, y, 0.03, t.stack(t.def(), Map.of()), 0.13);
        }
        hub.fitText(0.84, -0.7, 0.02, moving >= 0 ? "<yellow>Clique la case où le mettre" : "<dark_gray>" + place(slot) + " : clique l'objet à y mettre", 0.18, 1.6);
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
        hub.item(0.17, 0.27, 0.03, p.stack(), 0.2);
        hub.fitText(0.97, 0.3, 0.02, "<white><bold>" + p.thing.label(), 0.28, 1.3);
        hub.fitText(0.97, 0.21, 0.02, "<dark_gray>" + place(slot), 0.17, 1.3);
        double y = 0.08;
        if (p.thing.max() > 1) {
            row(y, "Quantité", "<white>" + p.amount(), () -> kit.amount(slot, step(p.amount(), -1)), () -> kit.amount(slot, step(p.amount(), 1)),
                    () -> kit.amount(slot, p.thing.max()));
            y -= 0.125;
        }
        for (Map.Entry<String, Integer> e : p.thing.enchants().entrySet()) {
            String k = e.getKey();
            int l = p.level(k);
            row(y, CustomKit.enchantName(k), (l == 0 ? "<dark_gray>" : "<#c79bff>") + ROMAN[l], () -> kit.level(slot, k, l - 1), () -> kit.level(slot, k, l + 1),
                    () -> kit.level(slot, k, e.getValue()));
            y -= 0.125;
        }
        if (p.thing.max() == 1 && p.thing.enchants().isEmpty()) {
            hub.fitText(0.84, 0, 0.02, "<gray>Rien à régler pour cet objet", 0.2, 1.5);
        }
        if (moving >= 0) {
            hub.fitText(0.84, -0.68, 0.02, "<yellow>Clique la case où le mettre", 0.24, 1.5);
            return;
        }
        hub.button(0.33, -0.68, 0.46, "Changer", "<gray>Mettre un autre objet dans cette case.", () -> {
            view = View.CATALOGUE;
            tab = p.thing.category();
            refresh();
        });
        hub.button(0.84, -0.68, 0.46, "Déplacer", "<gray>Puis clique la case où le mettre.", () -> {
            moving = slot;
            refresh();
        });
        hub.button(1.35, -0.68, 0.46, "Retirer", "<gray>Vider cette case.", () -> {
            kit.clear(slot);
            view = View.CATALOGUE;
            changed();
        });
    }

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

    /** Une ligne à régler : son nom, sa valeur, moins, plus et le maximum. */
    private void row(double y, String label, String value, Runnable less, Runnable more, Runnable max) {
        hub.rect(0.84, y, 1.62, 0.11, 0.006, WorldHub.DARK);
        hub.fitText(0.45, y + 0.003, 0.02, "<gray>" + label, 0.21, 0.78);
        hub.fitText(0.97, y + 0.003, 0.02, "<bold>" + value, 0.23, 0.2);
        hub.button(1.2, y, 0.14, 0.085, 0.22, "-", "<gray>Moins", () -> {
            less.run();
            changed();
        });
        hub.button(1.36, y, 0.14, 0.085, 0.22, "+", "<gray>Plus", () -> {
            more.run();
            changed();
        });
        hub.button(1.54, y, 0.18, 0.085, 0.18, "Max", "<gray>Au maximum", () -> {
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
        hub.fitText(0.84, 0.33, 0.02, "<white><bold>Tes kits perso", 0.26, 1.6);
        for (int i = 0; i < names.size(); i++) {
            int index = i;
            boolean on = i == chosen;
            double y = 0.18 - i * 0.13;
            hub.hot(0.84, y, 1.0, WorldHub.BH, on ? WorldHub.BTN : WorldHub.DARK, on ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER,
                    on ? WorldMenu.WHITE : WorldHub.FRAME, on ? "<gray>Le kit des défis et de Training." : "<gray>Prendre ce kit.", () -> {
                        if (index != duels.customChosen(me)) {
                            duels.chooseCustom(hub.viewer, index);
                            switchTo();
                            refresh();
                        }
                    });
            String label = (on ? "<white>" : "<gray>") + Text.escape(names.get(i)) + (duels.customEmpty(me, i) ? " <dark_gray>· vide" : "");
            hub.fitText(0.84, y + 0.003, 0.02, label, 0.2, 0.94);
        }
        double y = 0.18 - names.size() * 0.13 - 0.02;
        hub.kitField(0.84, y, 1.0, names.get(chosen), "Nom du kit", text -> {
            String error = duels.renameCustom(hub.viewer, text);
            if (error != null) {
                hub.bar(error);
            }
        });
        double ay = -0.68;
        if (names.size() < Duels.MAX_PERSOS) {
            hub.button(0.6, ay, 0.5, "+ Nouveau kit", "<gray>Un kit vide, choisi tout de suite.", () -> {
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
        hub.button(names.size() < Duels.MAX_PERSOS ? 1.12 : 0.84, ay, 0.46, confirmDelete ? "Confirmer ?" : "Supprimer",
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
        hub.fitText(0.84, 0.33, 0.02, "<white><bold>Partir de quel kit ?", 0.26, 1.6);
        List<Kit> list = Kit.playable().stream().filter(Kit::editable).toList();
        for (int i = 0; i < list.size(); i++) {
            Kit k = list.get(i);
            double x = 0.84 + (i % 5 - 2) * 0.33;
            double y = 0.06 - i / 5 * 0.36;
            hub.hot(x, y, 0.3, 0.32, WorldHub.DARK, WorldHub.DARK_HOVER, WorldHub.FRAME, "<gray>Recopier le kit " + k.colored() + "<gray>.", () -> {
                undo = kit.isEmpty() ? null : kit.copy();
                replace(CustomKit.from(k.contents(0)));
                hub.sound(Sound.ITEM_ARMOR_EQUIP_GENERIC, 0.6f, 1f);
                changed();
            });
            hub.item(x, y + 0.04, 0.03, new ItemStack(k.icon), 0.14);
            hub.fitText(x, y - 0.1, 0.02, "<white>" + k.label, 0.18, 0.27);
        }
        hub.button(0.84, -0.68, 0.7, "Retour aux objets", null, () -> {
            view = kit.get(slot) != null ? View.PIECE : View.CATALOGUE;
            refresh();
        });
    }
}
