package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.ApplicationManager;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Réglages des candidatures (menu vanilla) : activation, salle d'attente, messages, notifications, accueil, délais.
 */
public final class ApplicationSettingsMenu extends Screen {

    private static final String KEY = "applications.";
    private static final String PINK = "<" + ApplicationManager.PINK + ">";

    public ApplicationSettingsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return PINK + "<bold>Candidatures</bold> <dark_gray>• <gray>Réglages";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS);
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        boolean on = apps.enabled();

        // ── Interrupteur général ──
        if (!on && !apps.ready()) {
            text("<red><bold>● Candidatures désactivées</bold> <gray>: tout le monde peut jouer.",
                    "<gold>Pour les activer : <gray>crée d'abord les questions du formulaire",
                    "<dark_gray>(ou charge le formulaire d'exemple), puis reviens ici.");
            button(Icon.of(Material.BOOK), PINK + "Ouvrir le formulaire ▸", () -> new FormMenu(plugin, viewer).open());
        } else if (on) {
            text("<green><bold>● Candidatures activées</bold> <gray>: les joueurs sans candidature acceptée",
                    "<gray>arrivent dans la salle d'attente (le vide de l'End) et remplissent",
                    "<gray>le formulaire dans un menu. Les admins sont exemptés.");
            button(Icon.of(Material.LIME_CONCRETE), "<green>Activées ✔", List.of("<yellow>▸ Clic pour désactiver",
                    "<dark_gray>Les joueurs en attente sont libérés", "<dark_gray>et peuvent jouer."), () -> confirm("Désactiver les candidatures ?",
                    List.of("<gray>Tout le monde pourra jouer sans candidature.", "<gray>Les joueurs en attente sont libérés."), "<red>Désactiver", () -> {
                        apps.setEnabled(false);
                        new ApplicationSettingsMenu(plugin, viewer).done("Candidatures désactivées.");
                    }));
        } else {
            int concerned = apps.wouldKick();
            text("<red><bold>● Candidatures désactivées</bold> <gray>: tout le monde peut jouer.");
            button(Icon.of(Material.RED_CONCRETE), "<red>Désactivées ✖", List.of("<yellow>▸ Clic pour activer"), () -> confirm("Activer les candidatures ?",
                    concerned == 0 ? List.of("<gray>Les joueurs sans candidature acceptée", "<gray>passeront par le formulaire en se connectant.")
                            : List.of("<white>" + concerned + " joueur(s) connecté(s)</white> <gray>sans candidature acceptée",
                            "<gray>vont être <white>déconnectés</white> : en revenant, ils rempliront",
                            "<gray>le formulaire. Leur stuff et leur position sont", "<gray>gardés et rendus à l'acceptation."), "<green>Activer", () -> {
                        ApplicationSettingsMenu menu = new ApplicationSettingsMenu(plugin, viewer);
                        if (apps.setEnabled(true)) {
                            menu.done("Candidatures activées" + (concerned > 0 ? " : " + concerned + " joueur(s) déconnecté(s) pour remplir le formulaire." : "."));
                        } else {
                            menu.fail("Le formulaire est vide : ajoute au moins une question avant d'activer.");
                        }
                    }));
        }
        button(Icon.of(Material.SPYGLASS), "<" + ApplicationManager.BLUE + ">Aperçu du formulaire", List.of("<gray>Le menu exactement comme un", "<gray>candidat le voit (rien n'est enregistré)."),
                () -> ApplyScreen.preview(plugin, viewer, new ApplicationSettingsMenu(plugin, viewer)));
        button(Icon.of(Material.MAP), "<" + ApplicationManager.BLUE + ">✎ Éditeur web", fr.slipers.xsmp.web.WebEditor.tooltip(), () -> {
            close();
            plugin.webEditor().open(viewer);
        });

        // ── Salle d'attente ──
        configToggle(Icon.of(Material.OAK_SIGN), "<white>Titre d'arrivée", KEY + "waiting-room.title", true,
                List.of("<gray>Gros titre « CANDIDATURE » affiché", "<gray>avant l'ouverture du formulaire."), null);
        configText(Icon.of(Material.PAPER), "<white>Message de bienvenue", List.of("<gray>Affiché sur l'écran d'accueil", "<gray>du formulaire."),
                KEY + "messages.welcome", apps.welcomeText(), 600);
        configText(Icon.of(Material.MAP), "<white>Message après l'envoi", List.of("<gray>Écran de déconnexion après l'envoi.",
                "<white>\\<number></white> <gray>= numéro de candidature,", "<white>\\n</white> <gray>= retour à la ligne."), KEY + "messages.submitted-kick", apps.submittedKick(), 600);
        configText(Icon.of(Material.WRITTEN_BOOK), "<white>Message si règlement refusé", List.of("<gray>Écran de déconnexion quand le", "<gray>candidat refuse le règlement."),
                KEY + "messages.rules-kick", apps.rulesKick(), 600);
        configNumber(Icon.of(Material.CLOCK), "<white>Temps de lecture du règlement", List.of("<gray>Secondes avant que le candidat", "<gray>puisse cliquer « J'accepte »", "<gray>(0 = tout de suite)."),
                KEY + "rules-delay", 10, 0, 300, 5, " s", null);
        configToggle(Icon.of(Material.WRITABLE_BOOK), "<white>Réaccepter le règlement modifié", KEY + "rules-reaccept", true, List.of(
                "<gray>Quand tu modifies le règlement, chaque", "<gray>joueur (sauf les admins) doit le relire",
                "<gray>et l'accepter à sa prochaine connexion.", "<gray>Refus = déconnecté, sans rien perdre."), null);

        // ── Notifications admin ──
        configToggle(Icon.of(Material.GLOW_ITEM_FRAME), "<white>Titre pour les admins", KEY + "notify.title", true,
                List.of("<gray>« Nouvelle candidature » en grand", "<gray>(seulement pour les admins)."), null);
        configToggle(Icon.of(Material.NOTE_BLOCK), "<white>Son de notification", KEY + "notify.sound", true,
                List.of("<gray>Petit son quand une candidature arrive.", "<dark_gray>Hors ligne : rappel à la connexion."), null);

        // ── Accueil ──
        configToggle(Icon.of(Material.NAME_TAG), "<white>Titre « BIENVENUE »", KEY + "accepted.title", true,
                List.of("<gray>Gros titre et son pour le joueur accepté."), null);
        configToggle(Icon.of(Material.FIREWORK_STAR), "<white>Feux d'artifice", KEY + "accepted.fireworks", true,
                List.of("<gray>Quelques feux d'artifice autour de lui", "<gray>(sans dégâts)."), null);
        configToggle(Icon.of(Material.GOAT_HORN), "<white>Annonce au serveur", KEY + "accepted.announce", true,
                List.of("<gray>« X rejoint l'aventure ! » dans le chat,", "<gray>avec sa faction."), null);

        // ── Refus & factions ──
        configToggle(Icon.of(Material.REDSTONE), "<white>Refus automatique", KEY + "auto-refuse", false, List.of(
                "<gray>Activé : une réponse éliminatoire refuse", "<gray>la candidature tout de suite (sans dire", "<gray>laquelle au candidat).",
                "<gray>Désactivé : elle est juste signalée", "<gray>aux admins (⚠ dans la candidature)."), null);
        if (apps.autoRefuse()) {
            configNumber(Icon.of(Material.REDSTONE_TORCH), "<white>Délai après refus auto", List.of("<gray>Avant de pouvoir recandidater", "<gray>(0 = tout de suite)."),
                    KEY + "auto-refuse-hours", 24, 0, 720, 1, " h", null);
        }
        configNumber(Icon.of(Material.CLOCK), "<white>Délai de refus", List.of("<gray>Proposé quand tu refuses une", "<gray>candidature (et pour /xsmp candidatures refuser)."),
                KEY + "default-refuse-hours", 24, 1, 720, 1, " h", null);
        configText(Icon.of(Material.WRITABLE_BOOK), "<white>Préfixe du chat de faction", List.of("<gray>Un message qui commence par ce", "<gray>préfixe part dans le chat de faction."),
                KEY + "faction-chat-prefix", apps.factionChatPrefix(), 8);
    }
}
