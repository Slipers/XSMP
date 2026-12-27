package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.claim.Ritual;
import fr.slipers.xsmp.claim.RitualTiers;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Les paliers du rituel d'un territoire : l'Étoile, puis les offrandes de plus en plus chères (✔ franchi, ➤ le prochain).
 * Côté admin : remettre le territoire à l'Étoile, ou le faire monter / descendre d'un palier (crédits et chunks inchangés).
 */
public final class RitualTiersMenu extends Screen {

    private static final String GOLD = "<#ffd27f>";
    private static final String GREEN = "<#7bed9f>";
    private static final int SHOWN = 10;

    private final String owner;
    private final Screen parent;
    private final boolean admin;

    public RitualTiersMenu(XSMPPlugin plugin, Player viewer, String owner, Screen parent, boolean admin) {
        super(plugin, viewer);
        this.owner = owner;
        this.parent = parent;
        this.admin = admin;
    }

    @Override
    protected String title() {
        return GOLD + "<bold>✦ Paliers du rituel" + (admin ? "</bold> <dark_gray>• " + plugin.claims().ownerTag(owner) : "");
    }

    @Override
    protected Screen back() {
        return parent;
    }

    @Override
    protected void build() {
        Ritual ritual = plugin.ritual();
        ClaimManager c = plugin.claims();
        int stage = c.stage(owner);
        RitualTiers.Offering next = ritual.offeringAt(stage);
        text("<gray>Territoire : " + c.ownerTag(owner) + " <dark_gray>• <white>" + c.credits(owner) + "</white> <gray>crédit(s)",
                "<gray>Prochaine offrande : " + GOLD + Text.escape(next.label()) + "</#ffd27f> <gray>(" + Ritual.stageLabel(next) + ", <white>+"
                        + next.credits() + "</white> crédit" + (next.credits() > 1 ? "s" : "") + ")");
        if (ritual.battle()) {
            text("<dark_gray>Chaque offrande est défendue par 3 vagues de gardiens :", "<dark_gray>si vous tombez tous, elle est perdue.");
        }
        int tiers = ritual.tiers().size();
        int last = Math.max(tiers, stage + 1);
        int from = Math.max(0, Math.min(stage - 4, last - (SHOWN - 1)));
        for (int s = from; s <= last; s++) {
            RitualTiers.Offering o = ritual.offeringAt(s);
            String mark = s < stage ? GREEN + "✔ " : s == stage ? GOLD + "➤ " : "<dark_gray>○ ";
            String name = o.star() ? "L'Étoile" : "Palier " + s;
            Material m = o.item();
            item(new ItemStack(m, Math.max(1, Math.min(o.amount(), m.getMaxStackSize()))),
                    mark + "<white>" + name + "</white> <gray>— " + Text.escape(o.label()) + " <dark_gray>(+" + o.credits() + " cr.)"
                            + (s < stage ? " " + GREEN + "franchi" : s == stage ? " " + GOLD + "à offrir" : ""));
        }
        text("<dark_gray>Après le palier " + tiers + ", l'autel redemande toujours la même offrande.");
        if (!admin) {
            return;
        }
        text("", "<dark_gray>Changer le palier ne touche ni aux crédits ni aux chunks.");
        button(Icon.of(Material.NETHER_STAR), "<gold>Remettre à l'Étoile", List.of("<gray>Le territoire redevra offrir", "<gray>une étoile (stade 0)."),
                () -> confirm("Remettre à l'Étoile ?", List.of("<gray>" + c.ownerTag(owner) + " <gray>repart du début : prochaine offrande",
                        "<gray>= l'Étoile. Crédits et chunks gardés."), "<gold>Remettre à zéro", () -> {
                    c.setStage(owner, 0);
                    plugin.getLogger().info(viewer.getName() + " a remis le rituel de " + c.ownerName(owner) + " à l'Étoile.");
                    new RitualTiersMenu(plugin, viewer, owner, parent, true).done("Rituel remis à l'Étoile.");
                }));
        if (stage > 0) {
            button(Icon.item("arrow"), "<white>− 1 palier", List.of("<gray>Revenir au " + Ritual.stageLabel(ritual.offeringAt(stage - 1)) + "."), () -> {
                c.setStage(owner, stage - 1);
                done("Palier abaissé.");
            });
        }
        button(Icon.item("arrow"), "<white>+ 1 palier", List.of("<gray>Passer au " + Ritual.stageLabel(ritual.offeringAt(stage + 1)) + "."), () -> {
            c.setStage(owner, stage + 1);
            done("Palier relevé.");
        });
    }
}
