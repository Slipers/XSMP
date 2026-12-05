package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/** Refus d'une candidature (menu vanilla) : quand le joueur pourra-t-il recandidater ? */
public final class RefuseMenu extends Screen {

    private static final String RED = "#ff5e62";

    private final Application app;
    private final String reason;

    public RefuseMenu(XSMPPlugin plugin, Player viewer, Application app, String reason) {
        super(plugin, viewer);
        this.app = app;
        this.reason = reason == null || reason.isBlank() ? null : reason.strip();
    }

    @Override
    protected String title() {
        return "<" + RED + "><bold>Refuser</bold></" + RED + "> <dark_gray>• <white>" + Text.escape(app.name()) + " <dark_gray>#" + app.number();
    }

    @Override
    protected Screen back() {
        return new ApplicationMenu(plugin, viewer, app);
    }

    @Override
    protected void build() {
        text("<gray>Motif : <white>" + (reason == null ? "<dark_gray>aucun" : "« " + Text.escape(reason) + " »"),
                "<dark_gray>Le joueur verra ce motif quand il essaiera de se connecter.", "",
                "<white>Quand pourra-t-il recandidater ? <gray>Le refus est appliqué au clic.");
        int def = plugin.applications().defaultRefuseHours();
        option(Material.LIME_DYE, "<green>Tout de suite", "Dès sa prochaine connexion.", 0);
        option(Material.CLOCK, "<yellow>Dans 1 heure", "Le temps de se calmer.", 3_600_000L);
        option(Material.CLOCK, "<gold>Dans " + def + " heure" + (def > 1 ? "s" : "") + " <dark_gray>(défaut)", "Réglable dans les réglages des candidatures.", def * 3_600_000L);
        option(Material.CLOCK, "<gold>Dans 7 jours", "Une semaine pour mûrir sa candidature.", 7 * 86_400_000L);
        option(Material.CLOCK, "<#ff9a3c>Dans 30 jours", "Un mois.", 30 * 86_400_000L);
        button(Icon.of(Material.COMPASS), "<" + ApplicationManager.BLUE + ">Durée personnalisée", List.of("<gray>Ex : <white>2h<gray>, <white>3j<gray>, <white>1j12h"),
                () -> askText("Durée personnalisée", List.of("<gray>Dans combien de temps pourra-t-il recandidater ?", "<dark_gray>Ex : 2h, 3j, 1j12h"), "", 20, 1, input -> {
                    long seconds = Durations.parse(input.strip());
                    if (seconds <= 0) {
                        return "Durée invalide : écris par exemple 2h, 3j ou 1j12h.";
                    }
                    refuse(seconds * 1000L);
                    return null;
                }));
        button(Icon.of(Material.WITHER_ROSE), "<dark_red>Jamais", List.of("<gray>Le joueur ne pourra plus jamais", "<gray>candidater (bloqué à la connexion).",
                "<dark_gray>Tu pourras changer d'avis depuis", "<dark_gray>l'onglet Refusées."), () -> confirm("Refuser définitivement ?",
                List.of("<white>" + Text.escape(app.name()) + "</white> <gray>ne pourra plus jamais candidater."), "<dark_red>Refuser pour toujours",
                () -> refuse(Application.NEVER)));
        button(Icon.of(Material.WRITABLE_BOOK), "<gray>Changer le motif", () -> ApplicationMenu.askReason(this, app));
        exit("<gray>◀ Annuler", () -> new ApplicationMenu(plugin, viewer, app).open());
    }

    private void option(Material icon, String name, String line, long millis) {
        button(Icon.of(icon), name, List.of("<gray>" + line, "", "<yellow>▸ Clic pour refuser"), () -> refuse(millis));
    }

    private void refuse(long millis) {
        plugin.applications().refuse(app, reason, millis, viewer.getName());
        String when = millis == Application.NEVER ? "jamais" : millis <= 0 ? "tout de suite" : "dans " + Durations.formatLong(millis / 1000);
        new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0).done("<white>" + Text.escape(app.name()) + "</white> est refusé"
                + (reason == null ? "" : " <dark_gray>(" + Text.escape(reason) + ")") + "<green>. Recandidature : <white>" + when + "</white>.");
    }
}
