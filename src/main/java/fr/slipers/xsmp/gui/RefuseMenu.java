package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Refus d'une candidature : quand le joueur pourra-t-il recandidater ?
 */
public final class RefuseMenu extends Menu {

    private static final String RED = "#ff5e62";

    private final Application app;
    private final String reason;

    public RefuseMenu(XSMPPlugin plugin, Player viewer, Application app, String reason) {
        super(plugin, viewer);
        this.app = app;
        this.reason = reason == null || reason.isBlank() ? null : reason.trim();
    }

    @Override
    protected int rows() {
        return 4;
    }

    @Override
    protected String title() {
        return "<" + RED + "><bold>Refuser</bold></" + RED + "> <dark_gray>• " + Text.escape(app.name()) + " #" + app.number();
    }

    @Override
    protected Menu copy() {
        return new RefuseMenu(plugin, viewer, app, reason);
    }

    @Override
    protected void build() {
        set(4, Items.item(Material.WRITABLE_BOOK, "<" + RED + "><bold>Motif du refus",
                        List.of("<white>" + (reason == null ? "<gray>aucun motif" : "« " + Text.escape(reason) + " »"), "",
                                "<gray>Le joueur verra ce motif quand", "<gray>il essaiera de se connecter.", "",
                                "<yellow>▸ Clic pour changer le motif")),
                click -> ApplicationMenu.askReason(app, plugin, viewer));

        set(13, Items.item(Material.PAPER, "<white><bold>Quand peut-il recandidater ?",
                "<gray>Choisis un délai ci-dessous :", "<gray>le refus est appliqué tout de suite."));

        int def = plugin.applications().defaultRefuseHours();
        option(19, Material.LIME_DYE, "<green><bold>Tout de suite", "Il peut refaire une candidature", "dès sa prochaine connexion.", 0);
        option(20, Material.CLOCK, "<yellow><bold>Dans 1 heure", "Le temps de se calmer.", null, 3_600_000L);
        option(21, Material.CLOCK, "<gold><bold>Dans " + def + " heure" + (def > 1 ? "s" : "") + " <dark_gray>(par défaut)",
                "Délai par défaut, réglable", "dans les réglages des candidatures.", def * 3_600_000L);
        option(22, Material.CLOCK, "<gold><bold>Dans 7 jours", "Une semaine pour mûrir sa candidature.", null, 7 * 86_400_000L);
        option(23, Material.CLOCK, "<#ff9a3c><bold>Dans 30 jours", "Un mois.", null, 30 * 86_400_000L);
        set(24, Items.item(Material.COMPASS, "<" + ApplicationManager.BLUE + "><bold>Durée personnalisée",
                        "<gray>Écris une durée dans le chat :", "<white>2h<gray>, <white>3j<gray>, <white>1j12h<gray>...", "", "<yellow>▸ Clic"),
                click -> plugin.prompts().ask(viewer, "<white>Dans combien de temps pourra-t-il recandidater ? <gray>(ex : 2h, 3j, 1j12h)", input -> {
                    long seconds = Durations.parse(input);
                    if (seconds <= 0) {
                        Text.send(viewer, "<prefix><red>Durée invalide : <white>" + Text.escape(input));
                        copy().open();
                        return;
                    }
                    refuse(seconds * 1000L);
                    new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0).open();
                }, () -> copy().open()));
        set(25, Items.item(Material.WITHER_ROSE, "<dark_red><bold>Jamais",
                        "<gray>Le joueur ne pourra plus jamais", "<gray>candidater (il est bloqué à la connexion).", "",
                        "<dark_gray>Tu pourras toujours changer d'avis", "<dark_gray>depuis l'onglet Refusées.", "", "<red>▸ Clic pour refuser définitivement"),
                click -> {
                    refuse(Application.NEVER);
                    navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0));
                });

        set(27, Items.item(Material.ARROW, "<gray>◀ Annuler", "<gray>Retour à la candidature, sans refuser."),
                click -> navigate(new ApplicationMenu(plugin, viewer, app)));
    }

    private void option(int slot, Material icon, String name, String line1, String line2, long millis) {
        List<String> lore = line2 == null
                ? List.of("<gray>" + line1, "", "<yellow>▸ Clic pour refuser")
                : List.of("<gray>" + line1, "<gray>" + line2, "", "<yellow>▸ Clic pour refuser");
        set(slot, Items.item(icon, name, lore), click -> {
            refuse(millis);
            navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0));
        });
    }

    private void refuse(long millis) {
        plugin.applications().refuse(app, reason, millis, viewer.getName());
        String when = millis == Application.NEVER ? "jamais" : millis <= 0 ? "tout de suite" : "dans " + Durations.formatLong(millis / 1000);
        Text.send(viewer, "<prefix><" + RED + ">✖</" + RED + "> <white>" + Text.escape(app.name()) + "</white> <gray>est refusé"
                + (reason == null ? "" : " <dark_gray>(" + Text.escape(reason) + ")") + "<gray>. Recandidature : <white>" + when + "<gray>.");
    }
}
