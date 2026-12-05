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
        int unread = app.unreadByStaff();
        if (unread > 0) {
            info.add("<gold>✉ " + unread + " nouveau" + (unread > 1 ? "x" : "") + " message" + (unread > 1 ? "s" : "") + " du joueur dans la discussion");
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
        if (app.status() != Application.Status.PENDING && !app.messages().isEmpty()) {
            button(Icon.of(Material.WRITABLE_BOOK), "<gray>✉ Discussion <dark_gray>(historique)", List.of("<gray>" + app.messages().size() + " message(s) échangé(s)."),
                    () -> new Discussion(plugin, viewer, app, "").open());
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
        int unread = app.unreadByStaff();
        List<String> talkTip = new ArrayList<>();
        talkTip.add("<gray>Demande des précisions au joueur :");
        talkTip.add("<gray>il lit ton message à sa prochaine");
        talkTip.add("<gray>connexion (tout de suite s'il est là)");
        talkTip.add("<gray>et peut te répondre.");
        talkTip.add("");
        talkTip.add(app.messages().isEmpty() ? "<dark_gray>Aucun message pour l'instant." : "<gray>Messages : <white>" + app.messages().size());
        if (unread > 0) {
            talkTip.add("<gold>✉ " + unread + " réponse(s) à lire");
        }
        talkTip.add("");
        talkTip.add("<yellow>▸ Clic pour ouvrir");
        button(Icon.of(unread > 0 ? Material.WRITABLE_BOOK : Material.BOOK), (unread > 0 ? "<gold>" : BLUE) + "✉ Discussion"
                + (unread > 0 ? " <white>(" + unread + ")" : ""), talkTip, () -> new Discussion(plugin, viewer, app, "").open());
    }

    /** Discussion avec le candidat : derniers messages, puis un champ pour lui écrire. */
    public static final class Discussion extends Screen {
        private static final int SHOWN = 10;
        private final Application app;
        private final String draft;

        public Discussion(XSMPPlugin plugin, Player viewer, Application app, String draft) {
            super(plugin, viewer);
            this.app = app;
            this.draft = draft == null ? "" : draft;
        }

        @Override
        protected String title() {
            return PINK + "<bold>✉ Discussion</bold> <dark_gray>• <white>" + Text.escape(app.name());
        }

        @Override
        protected Screen back() {
            return new ApplicationMenu(plugin, viewer, app);
        }

        @Override
        protected int columns() {
            return 1;
        }

        @Override
        protected int buttonWidth() {
            return 200;
        }

        @Override
        protected void build() {
            ApplicationManager apps = plugin.applications();
            long readBefore = app.staffReadAt();
            apps.markStaffRead(app);
            boolean open = app.status() == Application.Status.PENDING;
            Player target = Bukkit.getPlayer(app.uuid());
            if (open) {
                text(target != null && apps.isWaiting(target) ? "<green>● En ligne <gray>: il reçoit ton message tout de suite."
                        : "<gray>● Hors ligne : il verra ton message à sa prochaine connexion.");
            } else {
                text("<dark_gray>Candidature " + (app.status() == Application.Status.ACCEPTED ? "acceptée" : "refusée") + " : discussion fermée.");
            }
            List<Application.Message> list = app.messages();
            text("");
            if (list.isEmpty()) {
                text("<dark_gray>Aucun message pour l'instant.");
            }
            if (list.size() > SHOWN) {
                text("<dark_gray>(" + (list.size() - SHOWN) + " message(s) plus ancien(s))");
            }
            for (Application.Message m : list.subList(Math.max(0, list.size() - SHOWN), list.size())) {
                boolean fresh = !m.staff() && m.at() > readBefore;
                String who = m.staff() ? BLUE + "<bold>" + Text.escape(m.author()) + "</bold> <dark_gray>(équipe)" : PINK + "<bold>" + Text.escape(app.name()) + "</bold>";
                text(who + " <dark_gray>· " + Durations.formatAbsolute(Instant.ofEpochMilli(m.at()).atZone(plugin.access().zone()))
                        + (fresh ? " <gold>● nouveau" : ""), "<white>" + Text.escape(m.text()), "");
            }
            if (!open) {
                return;
            }
            int streak = ApplicationManager.playerStreak(app);
            if (streak >= ApplicationManager.MAX_PLAYER_STREAK) {
                text("<dark_gray>Le joueur attend ta réponse pour pouvoir réécrire.");
            }
            textInput("msg", "<gray>Ton message à " + Text.escape(app.name()), draft, ApplicationManager.MESSAGE_LENGTH, 3);
            boolean attention = app.stage() == Application.Stage.ATTENTION;
            if (!attention) {
                boolInput("attention", "<#ff9f43>Passer en « " + Application.Stage.ATTENTION.label() + " »", true);
            }
            submit(Icon.gui("icon/checkmark"), GREEN + "<bold>✉ Envoyer", view -> {
                String input = view == null ? null : view.getText("msg");
                input = input == null ? "" : input.strip();
                if (input.isEmpty()) {
                    new Discussion(plugin, viewer, app, "").fail("Écris ton message avant de l'envoyer.");
                    return;
                }
                Boolean flag = attention || view == null ? Boolean.FALSE : view.getBoolean("attention");
                apps.staffMessage(app, viewer.getName(), input, Boolean.TRUE.equals(flag));
                new Discussion(plugin, viewer, app, "").done("Message envoyé" + (target != null && apps.isWaiting(target)
                        ? " : il le lit en ce moment." : " : il le verra à sa prochaine connexion."));
            });
            if (attention) {
                button(Icon.of(Material.SPYGLASS), "<gray>Repasser « " + Application.Stage.REVIEWING.shortLabel() + " »",
                        List.of("<gray>Quand tu as eu tes réponses.", "<dark_gray>(le joueur est prévenu)"), () -> {
                            apps.setStage(app, Application.Stage.REVIEWING);
                            new Discussion(plugin, viewer, app, "").done("Candidature repassée en examen.");
                        });
            }
            if (app.publicNote() != null) {
                button(Icon.of(Material.OAK_SIGN), "<gray>Effacer l'ancien message affiché", List.of("<gray>Ancien message fixe :", "<white>« " + Text.escape(app.publicNote()) + " »"), () -> {
                    apps.setPublicNote(app, null);
                    new Discussion(plugin, viewer, app, "").done("Ancien message effacé.");
                });
            }
        }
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
