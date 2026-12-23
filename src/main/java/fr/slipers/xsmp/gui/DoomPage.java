package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.doom.Doom;
import fr.slipers.xsmp.doom.DoomPiece;
import fr.slipers.xsmp.doom.Story;
import fr.slipers.xsmp.dungeon.Halls;
import fr.slipers.xsmp.dungeon.Lair;
import fr.slipers.xsmp.rig.Rig;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Sound;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.function.Supplier;

/**
 * La page « Armure de Doom » de l'onglet Donjons (SMP) : le joueur dans l'armure à gauche ; à droite, le chapitre en
 * cours, les trois reliques, puis les pièces à forger (ou les pouvoirs, une fois l'armure éveillée).
 */
final class DoomPage {

    private static final Color GREEN = Color.fromRGB(0x3dff8e);
    private static final Color GOLD = Color.fromRGB(0xe2c46a);
    private static final double X = 0.56;
    private static final double W = 2.42;
    private static final double MODEL_X = -1.24;

    private static final String[] GOALS = {
            "Gagne un donjon : son coffre cache un premier morceau de l'armure.",
            "En Difficile ou en Cauchemar, trouve les trois sceaux d'un donjon : son coffre te rend une relique.",
            "Apporte tes fragments et une armure en netherite à la forge de la salle du trône.",
            "Porte l'armure complète et traverse la Citadelle de Doom. Tes amis peuvent t'aider.",
            "L'armure t'obéit. Elle ne s'use plus, et tu peux retourner à la Citadelle quand tu veux."};

    private final WorldHub hub;
    private final XSMPPlugin plugin;
    private final Player viewer;
    private boolean fresh = true;

    DoomPage(WorldHub hub, XSMPPlugin plugin, Player viewer) {
        this.hub = hub;
        this.plugin = plugin;
        this.viewer = viewer;
    }

    private void enter(int first, double x, double y, int i) {
        if (fresh) {
            hub.appear(first, x, y, 0, -0.08, 0.95, i);
        }
    }

    void draw(Runnable exit) {
        Story s = plugin.doom().story(viewer.getUniqueId());
        int ch = s.chapter();
        hub.pageTitle(0.69, "Armure de Doom");

        // Lui, dans l'armure
        boolean awake = s.awake();
        ItemStack[] look = new ItemStack[4];
        for (DoomPiece d : DoomPiece.values()) {
            look[d.ordinal()] = d.make(awake);
        }
        hub.dressUp(look, MODEL_X, -0.52, 1.0);
        hub.hotOver(MODEL_X, 0, 0.95, 1.2, Color.fromARGB(0, 0, 0, 0), "<gray>Bouge la flèche sur le personnage pour le tourner", null);
        hub.bar(MODEL_X, -0.615, 0.86, 0.1, 0.004, "info", WorldHub.PANEL, awake ? GREEN : WorldHub.LINE);
        hub.text(MODEL_X, -0.613, 0.02, Holo.tech(awake ? "<#3dff8e>Éveillée" : ch == 4 ? "<#e2c46a>Endormie" : "<#7587a8>" + s.found() + (s.found() > 1 ? " fragments trouvés" : " fragment trouvé")), 0.18);

        steps(ch);
        int first = hub.drawn();
        hub.frame(X, 0.165, W, 0.3, 0.001, WorldHub.PANEL, GREEN);
        hub.fitText(X, 0.225, 0.02, Holo.title("<#3dff8e>" + Story.CHAPTERS[ch - 1]), 0.34, W - 0.2);
        String goal = GOALS[ch - 1];
        int cut = goal.length() < 62 ? -1 : goal.lastIndexOf(' ', goal.length() / 2 + 6);
        hub.fitText(X, cut < 0 ? 0.115 : 0.135, 0.02, "<gray>" + (cut < 0 ? goal : goal.substring(0, cut)), 0.19, W - 0.16);
        if (cut > 0) {
            hub.fitText(X, 0.07, 0.02, "<gray>" + goal.substring(cut + 1), 0.19, W - 0.16);
        }
        enter(first, X, 0.165, 1);

        relics(s);
        if (awake) {
            powers();
        } else {
            pieces(s);
        }

        hub.button(MODEL_X, -0.755, 0.46, 0.11, 0.225, "« Retour", "<gray>Revenir aux donjons.", exit);
        hub.button(X - 0.92, -0.755, 0.56, 0.11, 0.225, "Le journal", "<gray>Lire ce qu'il a laissé.", () -> away(() -> {
            plugin.doom().read(viewer);
            return null;
        }));
        if (ch >= 3) {
            hub.button(X - 0.18, -0.755, 0.72, 0.11, 0.225, "Salle du trône", "<gray>Sa forge y est encore chaude.", () -> away(() -> plugin.dungeons().halls().visit(viewer, Halls.Hall.THRONE)));
        }
        if (ch >= 4) {
            hub.mainButton(X + 0.76, -0.755, 0.86, awake ? GOLD : GREEN, awake ? "La Citadelle" : "L'épreuve",
                    "<gray>Dix manches en <#ff5e62>Cauchemar</#ff5e62>, puis son dernier gardien.\n<gray>Porte les quatre pièces. À l'entrée : <white>/donjon inviter", () -> {
                        hub.sound(Sound.BLOCK_END_PORTAL_SPAWN, 0.3f, 1.2f);
                        String no = plugin.doom().trial(viewer);
                        if (no != null) {
                            hub.bar(no);
                        } else {
                            plugin.worldMenus().forceClose(viewer);
                        }
                    });
        }
        fresh = false;
    }

    /** Ferme le menu, puis fait ça une fois le joueur revenu à sa place. */
    private void away(Supplier<String> then) {
        plugin.worldMenus().forceClose(viewer);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (viewer.isOnline()) {
                String no = then.get();
                if (no != null) {
                    fr.slipers.xsmp.util.Text.send(viewer, "<prefix><red>" + no);
                }
            }
        }, 6L);
    }

    private void steps(int ch) {
        double y = 0.475;
        double gap = 0.47;
        hub.bar(X, y - 0.025, W, 0.2, 0.003, "info", WorldHub.PANEL, null);
        for (int i = 0; i < 5; i++) {
            int n = i + 1;
            double x = X + (i - 2) * gap;
            if (i > 0) {
                hub.rect(x - gap / 2, y, gap - 0.13, 0.006, 0.01, n <= ch ? GREEN : WorldHub.LINE);
            }
            boolean done = n < ch || ch == 5;
            hub.sprite(x, y, 0.012, done ? "pas_fait" : n == ch ? "pas_ici" : "pas_apres", n <= ch ? GREEN : WorldHub.OFF_TINT, 1);
            hub.text(x, y - 0.075, 0.02, Holo.tech((n == ch ? "<white>" : done ? "<gray>" : "<#5a6b8c>") + (n > ch ? "? ? ?" : Story.CHAPTERS[i])), 0.13);
        }
    }

    private void relics(Story s) {
        double y = -0.135;
        for (int i = 0; i < 3; i++) {
            Lair l = Lair.OPEN.get(i);
            boolean has = s.has(l);
            double x = X + (i - 1) * 0.81;
            int first = hub.drawn();
            hub.hot(x, y, 0.78, 0.22, WorldHub.DARK, WorldHub.DARK_HOVER, has ? l.rgb() : WorldHub.LINE,
                    has ? l.colored() + "\n<gray>Cette relique est à toi." : l.colored() + "\n<gray>Trois sceaux y sont cachés, un par grande salle, en <#ff8a3c>Difficile</#ff8a3c> ou plus.", null);
            ItemDisplay d = hub.item(x - 0.28, y, 0.03, Rig.item("objet/relique_" + l.key() + "/root", null), 0.122);
            d.setBrightness(new Display.Brightness(has ? 15 : 1, has ? 15 : 0));
            hub.leftFit(x - 0.17, y + 0.035, 0.02, Holo.tech(has ? "<" + l.color + ">" + Doom.relicName(l) : "<#7587a8>? ? ?"), 0.17, 0.53);
            hub.leftFit(x - 0.17, y - 0.04, 0.02, Holo.tech(has ? "<gray>Trouvée" : "<#5a6b8c>" + l.shortLabel), 0.14, 0.53);
            enter(first, x, y, 2 + i);
        }
    }

    private void pieces(Story s) {
        double y = -0.435;
        int have = Doom.count(viewer);
        for (DoomPiece p : DoomPiece.values()) {
            int i = p.ordinal();
            double x = X + (i - 1.5) * 0.61;
            boolean done = s.has(p);
            boolean enough = have >= p.cost;
            int first = hub.drawn();
            hub.hot(x, y, 0.58, 0.32, WorldHub.DARK, WorldHub.DARK_HOVER, done ? GOLD : enough ? GREEN : WorldHub.LINE,
                    "<white>" + p.label + " de Doom\n<gray>" + p.cost + " fragments et " + (p == DoomPiece.PLASTRON || p == DoomPiece.MASQUE ? "un " : "des ") + p.wants + " en netherite. Les enchantements restent.\n<dark_gray>Incomplète, l'armure ne fait que protéger.", null);
            ItemDisplay d = hub.item(x - 0.18, y + 0.005, 0.03, Rig.item(p.model(done || enough), null), 0.175);
            d.setBrightness(new Display.Brightness(done || enough ? 15 : 3, done || enough ? 15 : 0));
            hub.leftFit(x - 0.045, y + 0.05, 0.02, Holo.tech((done ? "<#e2c46a>" : "<white>") + p.label), 0.17, 0.31);
            hub.leftFit(x - 0.045, y - 0.035, 0.02, Holo.tech(done ? "<gray>Forgé" + (i > 1 ? "es" : "") : "<" + (enough ? "#3dff8e" : "#8b99b5") + ">" + Math.min(have, p.cost) + " / " + p.cost), 0.19, 0.31);
            enter(first, x, y, 4 + i);
        }
    }

    private void powers() {
        double y = -0.435;
        String[][] all = {{"i_eclair", "Éclair", "Main vide + F", "<gray>Frappe jusqu'à 24 blocs, et rebondit sur deux autres cibles."},
                {"i_bouclier", "Bouclier", "Accroupi + F", "<gray>Quatre secondes. Il arrête tout, jusqu'à 15 cœurs de dégâts."},
                {"i_elytres", "Vol", "Saut en l'air", "<gray>Garde la touche pour foncer, plus vite qu'avec des fusées.\n<gray>L'énergie revient au sol. En l'air, l'armure brûle le <white>charbon</white> que tu as sur toi."},
                {"i_souffle", "Sur place", "Accroupi en vol", "<gray>Reste immobile en plein ciel. Saute pour repartir."},
                {"i_haut", "Bond, piqué", "Accroupi + saut", "<gray>Au sol : dix blocs de haut. En vol : tu fonces vers le sol, et l'impact frappe tout autour.\n<gray>Tu ne crains plus les chutes."}};
        for (int i = 0; i < all.length; i++) {
            double x = X + (i - 2) * 0.488;
            int first = hub.drawn();
            hub.hot(x, y, 0.466, 0.32, WorldHub.DARK, WorldHub.DARK_HOVER, GREEN, all[i][3], null);
            hub.icon(x, y + 0.075, all[i][0], GREEN, 0.1);
            hub.fitText(x, y - 0.02, 0.02, Holo.title("<white>" + all[i][1]), 0.23, 0.41);
            hub.fitText(x, y - 0.1, 0.02, Holo.tech("<gray>" + all[i][2]), 0.145, 0.42);
            enter(first, x, y, 4 + i);
        }
    }
}
