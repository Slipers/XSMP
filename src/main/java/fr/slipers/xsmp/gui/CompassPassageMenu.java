package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.claim.CompassPassage;
import fr.slipers.xsmp.claim.Ritual;
import fr.slipers.xsmp.util.Text;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Le Passage du Compas : l'arpenteur choisit l'héritier (un membre de sa faction près de l'autel), puis l'héritier
 * accepte ou refuse dans son propre écran.
 */
public final class CompassPassageMenu extends Screen {

    private static final String GOLD = "<#ffd27f>";

    public CompassPassageMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    /** Ouvre la proposition chez l'héritier. */
    public static void offer(XSMPPlugin plugin, Player heir) {
        new OfferScreen(plugin, heir).open();
    }

    @Override
    protected String title() {
        return GOLD + "<bold>✦ Passage du Compas";
    }

    @Override
    protected Screen back() {
        return new ClaimMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        Ritual ritual = plugin.ritual();
        CompassPassage passage = ritual.passage();
        int hours = ritual.passageCooldownHours();
        text("<gray>Transmets ton <white>Compas du Géomètre</white> à un autre membre de ta faction :",
                "<gray>il devient arpenteur à ta place, toi tu ne l'es plus.",
                "<gray>Vous devez être tous les deux près de l'autel (" + (int) CompassPassage.RADIUS + " blocs), et il doit accepter.",
                hours > 0 ? "<dark_gray>Un passage par faction toutes les " + hours + " h." : "<dark_gray>Pas de délai entre deux passages.");
        String error = passage == null ? "le Passage du Compas n'est pas disponible." : passage.check(viewer);
        if (error != null) {
            text("", "<gray>Pour l'instant… <white>" + Text.escape(error));
            return;
        }
        CompassPassage.Offer pending = passage.offerBy(viewer.getUniqueId());
        if (pending != null) {
            text("", GOLD + "✦ Proposé à <white>" + Text.escape(pending.heirName()) + "</white> <gray>— il a encore " + pending.secondsLeft() + " s pour répondre.");
        }
        List<Player> heirs = passage.heirs(viewer);
        if (heirs.isEmpty()) {
            text("", "<gray>Aucun héritier possible près de l'autel : il faut un membre de ta faction,",
                    "<gray>à moins de " + (int) CompassPassage.RADIUS + " blocs, qui ne soit pas déjà arpenteur.");
            button(Icon.item("arrow"), "<white>Actualiser", this::refresh);
            return;
        }
        text("", GOLD + "Choisis l'héritier :");
        String tag = plugin.claims().ownerTag(plugin.claims().ownerOf(viewer));
        for (Player heir : heirs) {
            String name = Text.escape(heir.getName());
            button(Icon.head(heir.getUniqueId()), "<white>" + name, List.of("<gray>Lui proposer ton compas.", "", "<yellow>▸ Clic"),
                    () -> confirm("Transmettre ton compas ?", List.of(
                            "<white>" + name + "</white> <gray>deviendra arpenteur de " + tag + "<gray>.",
                            "<gray>Toi, tu ne le seras plus (un nouveau rituel te le rendrait).",
                            hours > 0 ? "<gray>Prochain passage possible dans <white>" + hours + " h</white>." : "<gray>Pas de délai ensuite."),
                            GOLD + "✦ Proposer", () -> {
                                String err = passage.propose(viewer, heir);
                                if (err != null) {
                                    new CompassPassageMenu(plugin, viewer).fail(err);
                                } else {
                                    close();
                                }
                            }));
        }
    }

    /** Chez l'héritier : accepter ou refuser le compas. */
    public static final class OfferScreen extends Screen {

        OfferScreen(XSMPPlugin plugin, Player viewer) {
            super(plugin, viewer);
        }

        @Override
        protected String title() {
            return GOLD + "<bold>✦ Le Compas du Géomètre";
        }

        @Override
        protected void build() {
            CompassPassage passage = plugin.ritual().passage();
            CompassPassage.Offer o = passage == null ? null : passage.offerFor(viewer.getUniqueId());
            if (o == null) {
                text("<gray>Cette proposition n'est plus valable.");
                return;
            }
            ClaimManager claims = plugin.claims();
            String giver = Text.escape(o.giverName());
            text("<white>" + giver + "</white> <gray>veut te transmettre son <white>Compas du Géomètre</white>.",
                    "",
                    "<gray>Tu deviendras arpenteur de " + claims.ownerTag(o.owner()) + "<gray> : c'est toi qui",
                    "<gray>choisiras les chunks et enverras les demandes de territoire.",
                    "<gray>Reste près de l'autel pendant la cérémonie.",
                    "",
                    "<dark_gray>Encore " + o.secondsLeft() + " s pour répondre.");
            button(Icon.gui("icon/checkmark"), "<#7bed9f><bold>✔ Accepter", List.of("<gray>Le Passage commence aussitôt."), () -> {
                String err = passage.answer(viewer, true);
                if (err != null) {
                    fail(err);
                } else {
                    close();
                }
            });
            button(Icon.item("barrier"), "<red>Refuser", () -> {
                passage.answer(viewer, false);
                close();
            });
        }
    }
}
