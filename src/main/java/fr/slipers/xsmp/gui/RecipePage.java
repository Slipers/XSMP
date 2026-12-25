package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.doom.Doom;
import fr.slipers.xsmp.doom.DoomPiece;
import fr.slipers.xsmp.doom.Story;
import fr.slipers.xsmp.relic.Relics;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * La page « Recettes » de l'onglet Donjons (SMP) : ce qui se fabrique avec ce qu'on rapporte des donjons. En haut, la Faux
 * du Méridien et le Trophée de l'Arpenteur (table de craft) ; en bas, les quatre pièces de Doom (forge de la salle du trône).
 */
final class RecipePage {

    private static final Color GREEN = Color.fromRGB(0x3dff8e);
    private static final Color GOLD = Color.fromRGB(0xe2c46a);
    private static final Color ICE = Color.fromRGB(0x7fe9ff);
    private static final Color VIOLET = Color.fromRGB(0xc79bff);
    private static final double SLOT = 0.15;

    private final WorldHub hub;
    private final XSMPPlugin plugin;
    private final Player viewer;
    private boolean fresh = true;

    RecipePage(WorldHub hub, XSMPPlugin plugin, Player viewer) {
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
        hub.pageTitle(0.69, "Recettes");
        String shard = "<#7fe9ff>Éclat d'éclipse\n<gray>Tombé de l'Arpenteur Spectral, au bout des donjons.";
        craft(-0.9, ICE, Relics.scythe(), "<gradient:#7fe9ff:#c79bff>Faux du Méridien</gradient>",
                "<gray>Frappe d'un peu plus loin qu'une épée.\n<gray>Très rare dans les coffres, à partir de Difficile.", Relics.SCYTHE_SHAPE, shard, 0);
        craft(0.9, VIOLET, Relics.trophy(null), "<gradient:#7fe9ff:#c79bff>Trophée de l'Arpenteur</gradient>",
                "<gray>À poser chez soi.", Relics.TROPHY_SHAPE, shard, 1);
        int first = hub.drawn();
        hub.text(0, -0.2, 0.02, Holo.tech("<gray>À la forge de la salle du trône"), 0.17);
        enter(first, 0, -0.2, 2);
        Story s = plugin.doom() == null ? null : plugin.doom().story(viewer.getUniqueId());
        for (DoomPiece p : DoomPiece.values()) {
            forge(p, s != null && s.has(p));
        }
        hub.button(-1.24, -0.755, 0.46, 0.11, 0.225, "« Retour", "<gray>Revenir aux donjons.", exit);
        fresh = false;
    }

    /** Une recette de la table de craft : la grille, une flèche, l'objet. */
    private void craft(double x, Color edge, ItemStack result, String name, String use, String[] shape, String shard, int i) {
        double y = 0.19;
        int first = hub.drawn();
        hub.frame(x, y, 1.7, 0.66, 0.001, WorldHub.PANEL, edge);
        hub.fitText(x, y + 0.255, 0.02, Holo.title(name), 0.26, 1.5);
        double gx = x - 0.38;
        double gy = y - 0.06;
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                char k = shape[r].charAt(c);
                double sx = gx + (c - 1) * (SLOT + 0.012);
                double sy = gy - (r - 1) * (SLOT + 0.012);
                if (k == ' ') {
                    hub.rect(sx, sy, SLOT, SLOT, 0.008, WorldHub.DARK);
                    continue;
                }
                ItemStack stack = switch (k) {
                    case 'E' -> Relics.shards(1);
                    case 'H' -> new ItemStack(Material.NETHERITE_HOE);
                    case 'B' -> new ItemStack(Material.BREEZE_ROD);
                    case 'A' -> new ItemStack(Material.AMETHYST_BLOCK);
                    default -> new ItemStack(Material.POLISHED_DEEPSLATE);
                };
                String tip = switch (k) {
                    case 'E' -> shard;
                    case 'H' -> "<white>Houe en netherite";
                    case 'B' -> "<white>Bâton de Breeze";
                    case 'A' -> "<white>Bloc d'améthyste";
                    default -> "<white>Ardoise des abîmes polie";
                };
                hub.hot(sx, sy, SLOT, SLOT, WorldHub.DARK, WorldHub.DARK_HOVER, null, tip, null);
                hub.item(sx, sy, 0.03, stack, 0.1);
            }
        }
        hub.icon(x + 0.13, gy, "i_droite", WorldHub.OFF_TINT, 0.09);
        double rx = x + 0.5;
        hub.hot(rx, gy, 0.26, 0.26, WorldHub.DARK, WorldHub.DARK_HOVER, null, name + "\n" + use + "\n<dark_gray>À la table de craft.", null);
        boolean blade = Relics.isScythe(result); // son modèle est plus large que haut et décentré : recalé dans sa case
        hub.item(rx + (blade ? 0.076 : 0), gy + (blade ? 0.03 : 0), 0.03, result, blade ? 0.14 : 0.15);
        hub.text(rx, gy - 0.2, 0.02, Holo.tech("<#7587a8>Table de craft"), 0.13);
        enter(first, x, y, i);
    }

    /** Une pièce de Doom : la pièce en netherite, plus des fragments, à la forge. */
    private void forge(DoomPiece p, boolean done) {
        int i = p.ordinal();
        double x = (i - 1.5) * 0.88;
        double y = -0.45;
        int first = hub.drawn();
        hub.frame(x, y, 0.84, 0.36, 0.001, WorldHub.PANEL, done ? GOLD : GREEN);
        hub.fitText(x, y + 0.115, 0.02, Holo.title((done ? "<#e2c46a>" : "<#3dff8e>") + p.label + " de Doom"), 0.21, 0.76);
        double sy = y - 0.04;
        double a = x - 0.29;
        hub.hot(a, sy, SLOT, SLOT, WorldHub.DARK, WorldHub.DARK_HOVER, null,
                "<white>" + Character.toUpperCase(p.wants.charAt(0)) + p.wants.substring(1) + " en netherite\n<gray>Ses enchantements restent sur la pièce de Doom.", null);
        hub.item(a, sy, 0.03, new ItemStack(p.base), 0.1);
        hub.text(x - 0.15, sy, 0.02, Holo.tech("<#7587a8>+"), 0.2);
        double b = x - 0.01;
        hub.hot(b, sy, SLOT, SLOT, WorldHub.DARK, WorldHub.DARK_HOVER, null,
                "<gradient:#3dff8e:#e2c46a>" + p.cost + " fragments de Doom</gradient>\n<gray>Cachés dans les coffres des donjons.", null);
        hub.item(b, sy, 0.03, Doom.fragments(1), 0.1);
        hub.text(b + 0.045, sy - 0.05, 0.04, Holo.tech("<white>" + p.cost), 0.15);
        hub.icon(x + 0.135, sy, "i_droite", WorldHub.OFF_TINT, 0.07);
        double c = x + 0.29;
        hub.hot(c, sy, SLOT + 0.02, SLOT + 0.02, WorldHub.DARK, WorldHub.DARK_HOVER, null,
                "<white>" + p.label + " de Doom" + (done ? "\n<#e2c46a>Déjà forgée." : "") + "\n<gray>Seule, elle ne fait que protéger.", null);
        hub.item(c, sy, 0.03, p.make(false), 0.12);
        enter(first, x, y, 3 + i);
    }
}
