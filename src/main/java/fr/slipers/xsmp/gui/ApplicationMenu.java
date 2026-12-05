package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Une candidature (menu vanilla) : réponses du joueur, état visible par le candidat, décision (accepter avec une
 * faction, refuser avec un motif), messages et note admin.
 */
public final class ApplicationMenu extends Screen {

    private static final String RED = "#ff5e62";
    private static final String PINK = "<" + ApplicationManager.PINK + ">";
    private static final String GREEN = "<" + ApplicationManager.GREEN + ">";
    private static final String BLUE = "<" + ApplicationManager.BLUE + ">";

    private final Application app;

    public ApplicationMenu(XSMPPlugin plugin, Player viewer, Application app) {
        super(plugin, viewer);
        this.app = app;
        plugin.applications().markSeen(app, viewer);
    }

    @Override
    protected String title() {
        return PINK + "<bold>#" + app.number() + "</bold> <dark_gray>• <white>" + Text.escape(app.name());
    }

    @Override
    protected Screen back() {
        return new ApplicationsMenu(plugin, viewer, filterOf(app), 0);
    }

    private String date(long millis) {
        return Durations.formatAbsolute(Instant.ofEpochMilli(millis).atZone(plugin.access().zone()));
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        long now = System.currentTimeMillis();

        // ── En-tête ──
        List<String> info = new ArrayList<>();
        info.add((Bukkit.getPlayer(app.uuid()) != null ? "<green>● En ligne" : "<gray>● Hors ligne") + " <dark_gray>• "
                + (apps.hasSnapshot(app.uuid()) ? "<gray>ancien joueur (stuff et position mis de côté)" : "<gray>nouveau joueur"));
        if (app.submittedAt() > 0) {
            info.add("<gray>Envoyée le <white>" + date(app.submittedAt()) + (app.attempts() > 1 ? " <dark_gray>• tentative n°" + app.attempts() : ""));
        }
        if (app.seenBy() != null) {
            info.add("<gray>Consultée par <white>" + Text.escape(app.seenBy()) + "</white> le <white>" + date(app.seenAt()));
        }
        switch (app.status()) {
            case PENDING -> info.add("<gray>État vu par le joueur : <" + app.stage().color() + ">" + app.stage().label());
            case ACCEPTED -> {
                Faction f = apps.faction(app.faction());
                info.add(GREEN + "<bold>✔ ACCEPTÉE</bold> <gray>par <white>" + Text.escape(String.valueOf(app.decidedBy())) + "</white> le <white>" + date(app.decidedAt()));
                info.add("<gray>Faction : " + (f == null ? "<white>aucune" : f.tag()));
            }
            case REFUSED -> {
                info.add("<" + RED + "><bold>✖ REFUSÉE</bold></" + RED + "> <gray>par <white>" + Text.escape(String.valueOf(app.decidedBy())) + "</white> le <white>" + date(app.decidedAt()));
                info.add("<gray>Motif : <white>" + (app.reason() == null ? "aucun" : Text.escape(app.reason())));
                info.add("<gray>Recandidature : " + ApplicationsMenu.reapply(app, now));
            }
            case DRAFT -> info.add("<gray>Le joueur remplit son formulaire.");
        }
        if (app.publicNote() != null) {
            info.add("<gray>Message au joueur : <white>« " + Text.escape(app.publicNote()) + " »");
        }
        if (app.adminNote() != null) {
            info.add("<gray>Note admin : <white>" + Text.escape(app.adminNote()));
        }
        text(info);

        // ── Réponses ──
        List<Application.Answer> answers = app.answers();
        text("");
        if (answers.isEmpty()) {
            text("<dark_gray>Pas encore de réponses envoyées.");
        }
        for (int i = 0; i < answers.size(); i++) {
            Application.Answer a = answers.get(i);
            text(BLUE + (i + 1) + ". <gray>" + Text.escape(a.question()),
                    "   " + (a.refused() ? "<" + RED + ">» " + Text.escape(a.answer()) + " ⚠" : "<white>» " + Text.escape(a.answer())));
        }

        // ── Actions ──
        switch (app.status()) {
            case PENDING -> pendingActions();
            case ACCEPTED -> acceptedActions();
            case REFUSED -> refusedActions();
            case DRAFT -> {
            }
        }
        button(Icon.of(Material.NAME_TAG), "<gray>Note admin", List.of("<gray>Note privée, visible seulement", "<gray>par les admins.", "",
                "<gray>Actuelle : <white>" + (app.adminNote() == null ? "aucune" : Text.escape(app.adminNote()))), () -> askText("Note admin",
                List.of("<gray>Note privée sur <white>" + Text.escape(app.name()) + "</white> (vide = effacer) :"),
                app.adminNote() == null ? "" : app.adminNote(), 200, 3, input -> {
                    app.adminNote(input.isBlank() ? null : input.strip());
                    plugin.applications().saveData();
                    return null;
                }));
    }

    static ApplicationsMenu.Filter filterOf(Application a) {
        return switch (a.status()) {
            case ACCEPTED -> ApplicationsMenu.Filter.ACCEPTED;
            case REFUSED -> ApplicationsMenu.Filter.REFUSED;
            default -> ApplicationsMenu.Filter.PENDING;
        };
    }

    // ───────────────────────────── En attente ─────────────────────────────

    private void pendingActions() {
        ApplicationManager apps = plugin.applications();
        button(Icon.of(Material.EMERALD), GREEN + "<bold>✔ Accepter", List.of(
                "<gray>Le joueur peut jouer tout de suite :", "<gray>accueil avec titre, son, feux d'artifice", "<gray>et annonce (selon les réglages).",
                apps.factions().isEmpty() ? "<dark_gray>Aucune faction créée." : "<gray>Tu choisis sa faction juste après."), this::accept);
        button(Icon.of(Material.RED_CONCRETE), "<" + RED + "><bold>✖ Refuser", List.of(
                "<gray>Tu écris un motif (vu par le joueur),", "<gray>puis tu choisis quand il pourra", "<gray>recandidater."), () -> askReason(this, app));
        Application.Stage stage = app.stage();
        List<String> stageTip = new ArrayList<>();
        stageTip.add("<gray>Ce que le joueur voit quand il se connecte :");
        for (Application.Stage s : Application.Stage.values()) {
            stageTip.add((s == stage ? "<white>▶ " : "<dark_gray>  ") + "<" + s.color() + ">" + s.label());
        }
        stageTip.add("");
        stageTip.add("<yellow>▸ Clic pour choisir <dark_gray>(le joueur est prévenu)");
        button(Icon.of(Material.SPYGLASS), "<white>Avancement : <" + stage.color() + ">" + stage.shortLabel(), stageTip, () -> new StageScreen().open());
        button(Icon.of(Material.OAK_SIGN), BLUE + "Message au candidat", List.of("<gray>Affiché au joueur avec l'état de sa", "<gray>candidature (ex : « On en parle ce soir ! »).",
                "", "<gray>Actuel : <white>" + (app.publicNote() == null ? "aucun" : "« " + Text.escape(app.publicNote()) + " »")), () -> askText("Message au candidat",
                List.of("<gray>Message pour <white>" + Text.escape(app.name()) + "</white> (vide = effacer) :"),
                app.publicNote() == null ? "" : app.publicNote(), 200, 3, input -> {
                    apps.setPublicNote(app, input.isBlank() ? null : input);
                    return null;
                }));
    }

    private void accept() {
        ApplicationManager apps = plugin.applications();
        if (apps.factions().isEmpty()) {
            apps.accept(app, null, viewer.getName());
            new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0).done("<white>" + Text.escape(app.name()) + "</white> est accepté.");
        } else {
            new FactionPickMenu(plugin, viewer, app, FactionPickMenu.Mode.ACCEPT).open();
        }
    }

    /** Demande le motif du refus, puis ouvre le choix du délai. */
    static void askReason(Screen from, Application app) {
        from.askText("Motif du refus", List.of("<gray>Motif du refus pour " + PINK + Text.escape(app.name()) + "</" + ApplicationManager.PINK + "> :",
                "<dark_gray>Le joueur le verra. Laisse vide pour aucun motif."), app.reason() == null ? "" : app.reason(), 200, 3, input -> {
            String reason = input.isBlank() || input.strip().equalsIgnoreCase("aucun") ? null : input.strip();
            new RefuseMenu(from.plugin, from.viewer, app, reason).open();
            return null;
        });
    }

    private final class StageScreen extends Screen {
        StageScreen() {
            super(ApplicationMenu.this.plugin, ApplicationMenu.this.viewer);
        }

        @Override
        protected String title() {
            return PINK + "<bold>Avancement</bold> <dark_gray>• <white>" + Text.escape(app.name());
        }

        @Override
        protected Screen back() {
            return new ApplicationMenu(plugin, viewer, app);
        }

        @Override
        protected void build() {
            text("<gray>Ce que le joueur voit quand il se connecte.", "<dark_gray>Il est prévenu tout de suite s'il est connecté.");
            for (Application.Stage s : Application.Stage.values()) {
                boolean current = s == app.stage();
                button(Icon.NONE, "<" + s.color() + ">" + s.label() + (current ? " <white>◀" : ""), () -> {
                    if (!current) {
                        plugin.applications().setStage(app, s);
                    }
                    new ApplicationMenu(plugin, viewer, app).open();
                });
            }
        }
    }

    // ───────────────────────────── Acceptée ─────────────────────────────

    private void acceptedActions() {
        ApplicationManager apps = plugin.applications();
        Faction f = apps.faction(app.faction());
        button(Icon.of(f == null ? Material.WHITE_BANNER : f.banner()), "<gold>Changer de faction", List.of("<gray>Actuelle : " + (f == null ? "<white>aucune" : f.tag())),
                () -> new FactionPickMenu(plugin, viewer, app, FactionPickMenu.Mode.CHANGE).open());
        button(Icon.of(Material.IRON_DOOR), "<" + RED + ">Retirer l'accès", List.of("<gray>Le joueur devra refaire une candidature", "<gray>(son stuff et sa position sont gardés)."),
                () -> confirm("Retirer l'accès ?", List.of("<white>" + Text.escape(app.name()) + "</white> <gray>repassera par la salle d'attente",
                        "<gray>et devra refaire une candidature. Son stuff", "<gray>et sa position sont gardés."), "<red>Retirer l'accès", () -> {
                    apps.revoke(app);
                    new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.ACCEPTED, 0)
                            .done("Accès retiré à <white>" + Text.escape(app.name()) + "</white> : il devra refaire une candidature.");
                }));
    }

    // ───────────────────────────── Refusée ─────────────────────────────

    private void refusedActions() {
        ApplicationManager apps = plugin.applications();
        button(Icon.of(Material.EMERALD), GREEN + "✔ Accepter quand même", List.of("<gray>Annule le refus : le joueur pourra", "<gray>jouer à sa prochaine connexion."), () -> {
            if (apps.factions().isEmpty()) {
                apps.accept(app, null, viewer.getName());
                done("<white>" + Text.escape(app.name()) + "</white> est accepté.");
            } else {
                new FactionPickMenu(plugin, viewer, app, FactionPickMenu.Mode.ACCEPT).open();
            }
        });
        button(Icon.of(Material.CLOCK), "<gold>Modifier le refus", List.of("<gray>Recandidature : " + ApplicationsMenu.reapply(app, System.currentTimeMillis()),
                "<gray>Motif : <white>" + (app.reason() == null ? "aucun" : Text.escape(app.reason()))), () -> askReason(this, app));
        button(Icon.of(Material.LAVA_BUCKET), "<" + RED + ">Supprimer le dossier", List.of("<gray>Efface la candidature et son historique."),
                () -> confirm("Supprimer le dossier ?", List.of("<gray>Le dossier de <white>" + Text.escape(app.name()) + "</white> est effacé :",
                        "<gray>il pourra refaire une candidature à sa connexion."), "<red>Supprimer", () -> {
                    apps.delete(app);
                    new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.REFUSED, 0).done("Dossier de <white>" + Text.escape(app.name()) + "</white> supprimé.");
                }));
    }
}
