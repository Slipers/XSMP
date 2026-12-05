package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** /claim : le territoire de sa faction, demander le chunk où on est (validé par un admin), voir les bords. */
public final class ClaimMenu extends Screen {

    private static final String GREEN = "<#7bed9f>";

    public ClaimMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<gradient:#7bed9f:#7fe7ff><bold>⚑ Territoire</bold></gradient>";
    }

    @Override
    protected void build() {
        ClaimManager claims = plugin.claims();
        Faction mine = plugin.applications().factionOf(viewer.getUniqueId());
        Faction f = claims.claimingFaction(viewer);
        Location l = viewer.getLocation();
        int cx = l.getBlockX() >> 4;
        int cz = l.getBlockZ() >> 4;
        Faction here = claims.owner(l);
        if (f == null) {
            text(mine != null && mine.isWilderness() ? "<gray>Tu joues en solo " + mine.tag() + "<gray> : pas de territoire."
                    : "<gray>Tu n'as pas de faction : pas de territoire.");
        } else {
            text(f.tag() + " <dark_gray>• <white>" + claims.size(f.id()) + "</white> <gray>chunk(s) <dark_gray>• <white>"
                    + claims.credits(f.id()) + "</white> <gray>crédit(s)");
        }
        text("<gray>Ici : chunk <white>" + cx + ", " + cz + "</white> <dark_gray>• " + (here == null ? "<gray>zone libre" : here.tag()));

        if (f != null) {
            ClaimManager.Cost cost = claims.nextCost(f.id());
            String error = claims.check(viewer);
            List<String> tip = new ArrayList<>();
            tip.add("<gray>Demande ce chunk pour " + f.tag() + "<gray>.");
            tip.add("<gray>Un admin doit la valider.");
            tip.add("");
            tip.add(cost.founding()
                    ? "<gold>Fondation : <white>" + cost.amount() + " × " + ClaimManager.itemName(cost.item())
                    : "<gray>Coût : <white>" + cost.credits() + " crédit(s)");
            tip.add("<dark_gray>Rendu si la demande est refusée.");
            if (!cost.founding() && claims.adjacent()) {
                tip.add("<dark_gray>Doit toucher ton territoire.");
            }
            if (error != null) {
                tip.add("");
                tip.addAll(wrapRed(error));
            }
            button(Icon.of(cost.founding() ? cost.item() : Material.GREEN_BANNER), (error == null ? GREEN : "<gray>") + "⚑ Demander ce chunk", tip, () -> {
                String now = claims.check(viewer);
                if (now != null) {
                    fail(now);
                    return;
                }
                ClaimManager.Cost c = claims.nextCost(f.id());
                confirm("Demander ce chunk ?", List.of("<gray>Chunk <white>" + cx + ", " + cz + "</white> pour " + f.tag(),
                        c.founding() ? "<gold>" + c.amount() + " × " + ClaimManager.itemName(c.item()) + " <gray>sera mis de côté"
                                : "<white>" + c.credits() + " crédit(s) <gray>seront mis de côté",
                        "<gray>(rendu si un admin refuse)."), GREEN + "<bold>✔ Envoyer la demande", () -> {
                    String result = claims.submit(viewer);
                    if (result != null) {
                        new ClaimMenu(plugin, viewer).fail(result);
                    } else {
                        new ClaimMenu(plugin, viewer).done("Demande envoyée aux admins.");
                    }
                });
            });
            List<ClaimManager.Request> pending = claims.requestsOf(f.id());
            button(Icon.of(Material.WRITABLE_BOOK), "<white>Demandes en cours <gray>(" + pending.size() + ")",
                    List.of("<gray>Les demandes de ta faction", "<gray>en attente d'un admin."), () -> new PendingScreen().open());
        }
        button(Icon.of(Material.SPYGLASS), "<white>Voir les bords du chunk", List.of("<gray>Pendant 10 s : <green>vert</green> <gray>= ta faction,",
                "<red>rouge</red> <gray>= une autre, <white>blanc</white> <gray>= libre."), () -> {
            close();
            claims.showBorders(viewer);
        });
    }

    private static List<String> wrapRed(String s) {
        List<String> out = new ArrayList<>();
        for (String line : fr.slipers.xsmp.apply.ApplicationManager.wrap(s, 36)) {
            out.add("<red>" + Text.escape(line));
        }
        return out;
    }

    /** Les demandes de sa faction, qu'on peut annuler (objet ou crédits rendus). */
    private final class PendingScreen extends Screen {
        PendingScreen() {
            super(ClaimMenu.this.plugin, ClaimMenu.this.viewer);
        }

        @Override
        protected String title() {
            return GREEN + "<bold>Demandes en cours";
        }

        @Override
        protected Screen back() {
            return new ClaimMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            ClaimManager claims = plugin.claims();
            Faction f = claims.claimingFaction(viewer);
            List<ClaimManager.Request> list = f == null ? List.of() : claims.requestsOf(f.id());
            if (list.isEmpty()) {
                text("<gray>Aucune demande en attente.");
                return;
            }
            text("<gray>Clic pour annuler une demande (rendue).");
            for (ClaimManager.Request r : list) {
                String cost = r.founding() ? r.itemAmount() + " × " + ClaimManager.itemName(Material.matchMaterial(r.item()) == null
                        ? Material.NETHER_STAR : Material.matchMaterial(r.item())) : r.credits() + " crédit(s)";
                button(Icon.of(r.founding() ? Material.NETHER_STAR : Material.PAPER), "<white>" + r.x() + ", " + r.z() + " <dark_gray>(" + Text.escape(r.world()) + ")",
                        List.of("<gray>Par <white>" + Text.escape(r.byName()), "<gray>Mis de côté : <white>" + Text.escape(cost), "", "<yellow>▸ Clic pour annuler"),
                        () -> confirm("Annuler la demande ?", List.of("<gray>" + Text.escape(cost) + " sera rendu."), "<red>Annuler la demande", () -> {
                            claims.refuse(r, null, null);
                            new PendingScreen().done("Demande annulée.");
                        }));
            }
        }
    }
}
