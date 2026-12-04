package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Une candidature : réponses du joueur, état visible par le candidat, décision (accepter avec une faction, refuser avec un motif).
 */
public final class ApplicationMenu extends Menu {

    private static final int[] ANSWER_SLOTS = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private static final String RED = "#ff5e62";

    private final Application app;
    private boolean confirm;

    public ApplicationMenu(XSMPPlugin plugin, Player viewer, Application app) {
        super(plugin, viewer);
        this.app = app;
        plugin.applications().markSeen(app, viewer);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<" + ApplicationManager.PINK + "><bold>#" + app.number() + "</bold></" + ApplicationManager.PINK + "> <dark_gray>• " + Text.escape(app.name());
    }

    @Override
    protected Menu copy() {
        return new ApplicationMenu(plugin, viewer, app);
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
        info.add("<dark_gray>Candidature #" + app.number());
        info.add(Bukkit.getPlayer(app.uuid()) != null ? "<green>● En ligne" : "<gray>● Hors ligne");
        info.add("");
        if (app.submittedAt() > 0) {
            info.add("<gray>Envoyée le <white>" + date(app.submittedAt()));
        }
        if (app.seenBy() != null) {
            info.add("<gray>Consultée par <white>" + Text.escape(app.seenBy()) + "</white> le <white>" + date(app.seenAt()));
        }
        if (app.attempts() > 1) {
            info.add("<gray>Tentative n°<white>" + app.attempts());
        }
        info.add(apps.hasSnapshot(app.uuid()) ? "<gray>Ancien joueur : <white>stuff et position mis de côté" : "<gray>Nouveau joueur");
        info.add("");
        switch (app.status()) {
            case PENDING -> info.add("<gray>État visible par le joueur : <" + app.stage().color() + ">" + app.stage().label());
            case ACCEPTED -> {
                Faction f = apps.faction(app.faction());
                info.add("<green><bold>✔ ACCEPTÉE</bold></green> <gray>par <white>" + Text.escape(String.valueOf(app.decidedBy())));
                info.add("<gray>le <white>" + date(app.decidedAt()));
                info.add("<gray>Faction : " + (f == null ? "<white>aucune" : f.tag()));
            }
            case REFUSED -> {
                info.add("<" + RED + "><bold>✖ REFUSÉE</bold></" + RED + "> <gray>par <white>" + Text.escape(String.valueOf(app.decidedBy())));
                info.add("<gray>le <white>" + date(app.decidedAt()));
                info.add("<gray>Motif : <white>" + (app.reason() == null ? "aucun" : Text.escape(app.reason())));
                info.add("<gray>Recandidature : " + ApplicationsMenu.reapply(app, now));
            }
            case DRAFT -> info.add("<gray>Le joueur remplit son formulaire.");
        }
        if (app.publicNote() != null) {
            info.add("");
            info.add("<gray>Message au joueur : <white>« " + Text.escape(app.publicNote()) + " »");
        }
        if (app.adminNote() != null) {
            info.add("<gray>Note admin : <white>" + Text.escape(app.adminNote()));
        }
        set(4, Items.glow(Items.head(app.uuid(), app.name(), "<gradient:#ffb347:#ff5e62><bold>" + Text.escape(app.name()) + "</bold></gradient>", info)));

        // ── Réponses ──
        List<Application.Answer> answers = app.answers();
        if (answers.isEmpty()) {
            set(22, Items.item(Material.FEATHER, "<gray>Pas encore de réponses envoyées"));
        }
        for (int i = 0; i < Math.min(ANSWER_SLOTS.length, answers.size()); i++) {
            Application.Answer a = answers.get(i);
            List<String> lore = new ArrayList<>();
            for (String line : ApplicationManager.wrap(a.question(), 38)) {
                lore.add("<gray>" + Text.escape(line));
            }
            lore.add("");
            boolean first = true;
            for (String line : ApplicationManager.wrap(a.answer(), 38)) {
                lore.add((a.refused() ? "<" + RED + ">" : "<white>") + (first ? "» " : "  ") + Text.escape(line));
                first = false;
            }
            if (a.refused()) {
                lore.add("");
                lore.add("<" + RED + ">⚠ Réponse éliminatoire");
            }
            set(ANSWER_SLOTS[i], Items.amount(Items.item(a.refused() ? Material.REDSTONE : Material.PAPER,
                    (a.refused() ? "<" + RED + ">" : "<" + ApplicationManager.BLUE + ">") + "<bold>Question " + (i + 1), lore), i + 1));
        }
        if (answers.size() > ANSWER_SLOTS.length) {
            set(35, Items.item(Material.BOOK, "<yellow><bold>+ " + (answers.size() - ANSWER_SLOTS.length) + " autre(s) réponse(s)", "", "<yellow>▸ Clic : tout lire dans le chat"),
                    click -> showInChat());
        }

        // ── Actions ──
        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new ApplicationsMenu(plugin, viewer, filterOf(app), 0)));
        set(53, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
        switch (app.status()) {
            case PENDING -> pendingActions();
            case ACCEPTED -> acceptedActions();
            case REFUSED -> refusedActions();
            case DRAFT -> {
            }
        }
        adminNote(52);
    }

    private static ApplicationsMenu.Filter filterOf(Application a) {
        return switch (a.status()) {
            case ACCEPTED -> ApplicationsMenu.Filter.ACCEPTED;
            case REFUSED -> ApplicationsMenu.Filter.REFUSED;
            default -> ApplicationsMenu.Filter.PENDING;
        };
    }

    private void showInChat() {
        closeLater();
        Text.send(viewer, "<prefix><gray>Réponses de <white>" + Text.escape(app.name()) + "</white> <dark_gray>(#" + app.number() + ")");
        int i = 1;
        for (Application.Answer a : app.answers()) {
            Text.send(viewer, " <dark_gray>" + i++ + ".</dark_gray> <gray>" + Text.escape(a.question()));
            Text.send(viewer, "    <dark_gray>»</dark_gray> " + (a.refused() ? "<" + RED + ">" : "<white>") + Text.escape(a.answer()));
        }
    }

    // ───────────────────────────── En attente ─────────────────────────────

    private void pendingActions() {
        ApplicationManager apps = plugin.applications();
        List<Faction> factions = apps.factions();
        set(47, Items.glow(Items.item(Material.EMERALD, "<" + ApplicationManager.GREEN + "><bold>✔ Accepter",
                        "<gray>Le joueur peut jouer tout de suite :", "<gray>accueil avec title, son, feux d'artifice", "<gray>et annonce au serveur (selon les réglages).", "",
                        factions.isEmpty() ? "<dark_gray>Aucune faction créée." : "<gray>Tu choisiras sa faction à l'étape suivante.", "",
                        "<yellow>▸ Clic pour accepter")),
                click -> {
                    if (factions.isEmpty()) {
                        apps.accept(app, null, viewer.getName());
                        accepted(null);
                        navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.PENDING, 0));
                    } else {
                        navigate(new FactionPickMenu(plugin, viewer, app, FactionPickMenu.Mode.ACCEPT));
                    }
                });

        set(48, Items.item(Material.RED_CONCRETE, "<" + RED + "><bold>✖ Refuser",
                        "<gray>Tu écris un motif (vu par le joueur),", "<gray>puis tu choisis quand il pourra", "<gray>recandidater : tout de suite, plus tard", "<gray>ou jamais.", "",
                        "<yellow>▸ Clic pour refuser"),
                click -> askReason(app, plugin, viewer));

        Application.Stage stage = app.stage();
        List<String> stageLore = new ArrayList<>();
        stageLore.add("<gray>Ce que le joueur voit quand il se connecte :");
        stageLore.add("");
        for (Application.Stage s : Application.Stage.values()) {
            boolean current = s == stage;
            stageLore.add((current ? "<white>▶ " : "<dark_gray>  ") + "<" + s.color() + ">" + s.label() + (current ? " <white>◀" : ""));
        }
        stageLore.add("");
        stageLore.add("<dark_gray>Le joueur est prévenu s'il est connecté.");
        stageLore.add("<yellow>▸ Clic gauche : état suivant");
        stageLore.add("<yellow>▸ Clic droit : état précédent");
        set(49, Items.item(Material.SPYGLASS, "<" + stage.color() + "><bold>Avancement : " + stage.shortLabel(), stageLore), click -> {
            Application.Stage[] all = Application.Stage.values();
            int next = (stage.ordinal() + (click.isRightClick() ? all.length - 1 : 1)) % all.length;
            apps.setStage(app, all[next]);
            refresh();
        });

        List<String> noteLore = new ArrayList<>();
        noteLore.add("<gray>Message affiché au joueur avec l'état");
        noteLore.add("<gray>de sa candidature (ex : « On en parle");
        noteLore.add("<gray>ce soir, patience ! »).");
        noteLore.add("");
        noteLore.add("<gray>Actuel : <white>" + (app.publicNote() == null ? "aucun" : "« " + Text.escape(app.publicNote()) + " »"));
        noteLore.add("");
        noteLore.add("<yellow>▸ Clic gauche : écrire un message");
        if (app.publicNote() != null) {
            noteLore.add("<yellow>▸ Clic droit : effacer");
        }
        set(50, Items.item(Material.OAK_SIGN, "<" + ApplicationManager.BLUE + "><bold>Message au candidat", noteLore), click -> {
            if (click.isRightClick()) {
                apps.setPublicNote(app, null);
                refresh();
                return;
            }
            ask("<white>Message pour <" + ApplicationManager.PINK + ">" + Text.escape(app.name()) + "</" + ApplicationManager.PINK + "> ?", input -> {
                apps.setPublicNote(app, input);
                Text.send(viewer, "<prefix><green>Message enregistré" + (Bukkit.getPlayer(app.uuid()) != null ? " et envoyé au joueur." : " : le joueur le verra en se connectant."));
            });
        });
    }

    private void accepted(Faction f) {
        playSuccess();
        Text.send(viewer, "<prefix><" + ApplicationManager.GREEN + ">✔</" + ApplicationManager.GREEN + "> <white>" + Text.escape(app.name())
                + "</white> <gray>est accepté" + (f == null ? "." : " dans la faction " + f.tag() + "<gray>."));
    }

    /** Demande le motif du refus dans le chat puis ouvre le choix du délai. */
    static void askReason(Application app, XSMPPlugin plugin, Player viewer) {
        plugin.prompts().ask(viewer, "<white>Motif du refus pour <" + ApplicationManager.PINK + ">" + Text.escape(app.name()) + "</" + ApplicationManager.PINK
                        + "> ? <gray>(le joueur le verra, ou <white>aucun</white>)",
                input -> new RefuseMenu(plugin, viewer, app, input.equalsIgnoreCase("aucun") ? null : input).open(),
                () -> new ApplicationMenu(plugin, viewer, app).open());
    }

    // ───────────────────────────── Acceptée ─────────────────────────────

    private void acceptedActions() {
        ApplicationManager apps = plugin.applications();
        Faction f = apps.faction(app.faction());
        set(47, Items.item(f == null ? Material.WHITE_BANNER : f.banner(), "<gold><bold>Changer de faction",
                        "<gray>Faction actuelle : " + (f == null ? "<white>aucune" : f.tag()), "", "<yellow>▸ Clic pour choisir"),
                click -> navigate(new FactionPickMenu(plugin, viewer, app, FactionPickMenu.Mode.CHANGE)));
        if (confirm) {
            set(49, Items.glow(Items.item(Material.TNT, "<" + RED + "><bold>Confirmer le retrait ?",
                            "<gray>" + Text.escape(app.name()) + " repassera par la salle", "<gray>d'attente et devra refaire une candidature.", "<gray>Son stuff et sa position sont gardés.", "",
                            "<red>▸ Clic pour confirmer")),
                    click -> {
                        apps.revoke(app);
                        Text.send(viewer, "<prefix><gray>Accès retiré à <white>" + Text.escape(app.name()) + "</white> : il devra refaire une candidature.");
                        navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.ACCEPTED, 0));
                    });
            set(50, Items.item(Material.LIME_DYE, "<green>Annuler"), click -> {
                confirm = false;
                refresh();
            });
        } else {
            set(49, Items.item(Material.IRON_DOOR, "<" + RED + "><bold>Retirer l'accès",
                            "<gray>Le joueur devra refaire une candidature", "<gray>(son stuff et sa position sont gardés).", "", "<yellow>▸ Clic"),
                    click -> {
                        confirm = true;
                        refresh();
                    });
        }
    }

    // ───────────────────────────── Refusée ─────────────────────────────

    private void refusedActions() {
        ApplicationManager apps = plugin.applications();
        set(47, Items.item(Material.EMERALD, "<" + ApplicationManager.GREEN + "><bold>✔ Accepter quand même",
                        "<gray>Annule le refus : le joueur pourra", "<gray>jouer à sa prochaine connexion.", "", "<yellow>▸ Clic"),
                click -> {
                    if (apps.factions().isEmpty()) {
                        apps.accept(app, null, viewer.getName());
                        accepted(null);
                        refresh();
                    } else {
                        navigate(new FactionPickMenu(plugin, viewer, app, FactionPickMenu.Mode.ACCEPT));
                    }
                });
        boolean canNow = app.canReapply(System.currentTimeMillis());
        set(48, Items.item(canNow ? Material.GRAY_DYE : Material.CLOCK, "<gold><bold>Modifier le refus",
                        "<gray>Recandidature : " + ApplicationsMenu.reapply(app, System.currentTimeMillis()), "<gray>Motif : <white>" + (app.reason() == null ? "aucun" : Text.escape(app.reason())), "",
                        "<yellow>▸ Clic : changer le motif et le délai"),
                click -> askReason(app, plugin, viewer));
        if (confirm) {
            set(49, Items.glow(Items.item(Material.TNT, "<" + RED + "><bold>Confirmer la suppression ?",
                            "<gray>Le dossier est effacé : le joueur pourra", "<gray>refaire une candidature à sa connexion.", "", "<red>▸ Clic pour confirmer")),
                    click -> {
                        apps.delete(app);
                        Text.send(viewer, "<prefix><gray>Dossier de <white>" + Text.escape(app.name()) + "</white> supprimé.");
                        navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.REFUSED, 0));
                    });
            set(50, Items.item(Material.LIME_DYE, "<green>Annuler"), click -> {
                confirm = false;
                refresh();
            });
        } else {
            set(49, Items.item(Material.LAVA_BUCKET, "<" + RED + "><bold>Supprimer le dossier",
                            "<gray>Efface la candidature et son historique.", "", "<yellow>▸ Clic"),
                    click -> {
                        confirm = true;
                        refresh();
                    });
        }
    }

    private void adminNote(int slot) {
        List<String> lore = new ArrayList<>();
        lore.add("<gray>Note privée, visible seulement");
        lore.add("<gray>par les admins.");
        lore.add("");
        lore.add("<gray>Actuelle : <white>" + (app.adminNote() == null ? "aucune" : Text.escape(app.adminNote())));
        lore.add("");
        lore.add("<yellow>▸ Clic gauche : écrire");
        if (app.adminNote() != null) {
            lore.add("<yellow>▸ Clic droit : effacer");
        }
        set(slot, Items.item(Material.NAME_TAG, "<gray><bold>Note admin", lore), click -> {
            if (click.isRightClick()) {
                app.adminNote(null);
                plugin.applications().saveData();
                refresh();
                return;
            }
            ask("<white>Note admin pour <" + ApplicationManager.PINK + ">" + Text.escape(app.name()) + "</" + ApplicationManager.PINK + "> ?", input -> {
                app.adminNote(input.trim());
                plugin.applications().saveData();
                Text.send(viewer, "<prefix><green>Note enregistrée.");
            });
        });
    }
}
