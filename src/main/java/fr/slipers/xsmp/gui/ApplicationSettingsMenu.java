package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Réglages des candidatures : activation, salle d'attente, messages, notifications, accueil, délais.
 */
public final class ApplicationSettingsMenu extends Menu {

    private static final String KEY = "applications.";

    private boolean confirm;

    public ApplicationSettingsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<" + ApplicationManager.PINK + "><bold>Candidatures</bold></" + ApplicationManager.PINK + "> <dark_gray>• Réglages";
    }

    @Override
    protected Menu copy() {
        return new ApplicationSettingsMenu(plugin, viewer);
    }

    private void label(int slot, Material icon, String name, String... lore) {
        set(slot, Items.item(icon, name, lore));
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();

        // ── Interrupteur général ──
        boolean on = apps.enabled();
        long concerned = Bukkit.getOnlinePlayers().stream().filter(p -> !ApplicationManager.exempt(p)
                && (apps.application(p.getUniqueId()) == null || apps.application(p.getUniqueId()).status() != fr.slipers.xsmp.apply.Application.Status.ACCEPTED)).count();
        if (confirm) {
            set(4, Items.glow(Items.item(Material.TNT, "<gold><bold>Activer les candidatures ?",
                            "<white>" + concerned + " joueur(s) connecté(s)</white> <gray>sans candidature", "<gray>acceptée vont passer <white>tout de suite</white> en", "<gray>salle d'attente (leur stuff et leur position", "<gray>sont gardés et rendus à l'acceptation).", "",
                            "<yellow>▸ Clic pour confirmer")),
                    click -> {
                        confirm = false;
                        if (apps.setEnabled(true)) {
                            Text.send(viewer, "<prefix><green>Candidatures activées : les nouveaux joueurs passent par le formulaire.");
                        } else {
                            playError();
                            Text.send(viewer, "<prefix><red>Le formulaire est vide : ajoute au moins une question avant d'activer.");
                        }
                        refresh();
                    });
            set(5, Items.item(Material.LIME_DYE, "<green>Annuler"), click -> {
                confirm = false;
                refresh();
            });
        } else if (!on && !apps.ready()) {
            // Formulaire vide : on ne peut pas activer, on guide vers le formulaire
            set(4, Items.item(Material.RED_CONCRETE, "<red><bold>● CANDIDATURES DÉSACTIVÉES",
                            "<gray>Tout le monde peut jouer sans candidature.", "",
                            "<gold>Pour les activer :",
                            "<white>  1. <gray>Crée les questions du formulaire", "<dark_gray>     (ou charge le formulaire d'exemple)",
                            "<white>  2. <gray>Reviens ici et clique pour activer", "",
                            "<yellow>▸ Clic : ouvrir le formulaire"),
                    click -> navigate(new FormMenu(plugin, viewer)));
        } else {
            var item = Items.item(on ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
                    on ? "<green><bold>● CANDIDATURES ACTIVÉES" : "<red><bold>● CANDIDATURES DÉSACTIVÉES",
                    on ? List.of("<gray>Les joueurs sans candidature acceptée", "<gray>arrivent en salle d'attente et remplissent", "<gray>le formulaire. Les admins sont exemptés.", "",
                            "<yellow>▸ Clic pour désactiver <dark_gray>(les joueurs en attente", "<dark_gray>sont libérés et peuvent jouer)")
                            : List.of("<gray>Tout le monde peut jouer sans candidature.", "",
                            "<yellow>▸ Clic pour activer"));
            set(4, on ? Items.glow(item) : item, click -> {
                if (on) {
                    apps.setEnabled(false);
                    Text.send(viewer, "<prefix><gray>Candidatures désactivées.");
                    refresh();
                } else {
                    confirm = true;
                    refresh();
                }
            });
        }

        // ── Salle d'attente ──
        label(10, Material.ENDER_EYE, "<" + ApplicationManager.BLUE + "><bold>Salle d'attente",
                "<gray>Le candidat est dans le vide, immobile,", "<gray>invincible et invisible des autres joueurs.", "<gray>Il ne voit que le chat du formulaire.");
        configToggle(12, Material.INK_SAC, "Cécité", KEY + "waiting-room.blindness", true,
                List.of("<gray>Écran noir pendant l'attente."), null);
        configToggle(13, Material.OAK_SIGN, "Title « REGARDE LE CHAT »", KEY + "waiting-room.title", true,
                List.of("<gray>Gros titre affiché à l'arrivée."), null);
        configText(14, Material.PAPER, "<white><bold>Message de bienvenue",
                List.of("<gray>Affiché en haut du formulaire."), KEY + "messages.welcome", apps.welcomeText(),
                "<white>Nouveau message de bienvenue ? <gray>(couleurs MiniMessage acceptées)");
        configText(15, Material.MAP, "<white><bold>Message après l'envoi",
                List.of("<gray>Écran de déconnexion après l'envoi.", "<gray><white>\\<number></white> = numéro de candidature,", "<gray><white>\\n</white> = retour à la ligne."),
                KEY + "messages.submitted-kick", apps.submittedKick(), "<white>Nouveau message après l'envoi ? <gray>(\\<number> = numéro, \\n = ligne)");
        configText(16, Material.WRITTEN_BOOK, "<white><bold>Message si règlement refusé",
                List.of("<gray>Écran de déconnexion quand le candidat", "<gray>refuse le règlement."),
                KEY + "messages.rules-kick", apps.rulesKick(), "<white>Nouveau message si le règlement est refusé ?");

        // ── Notifications admin ──
        label(19, Material.BELL, "<gold><bold>Notifications admin",
                "<gray>Nouvelle candidature : message dans le chat", "<gray>avec un bouton [Voir], et ces options.", "<gray>Hors ligne : rappel à ta prochaine connexion.");
        configToggle(21, Material.GLOW_ITEM_FRAME, "Title pour les admins", KEY + "notify.title", true,
                List.of("<gray>« Nouvelle candidature » en grand", "<gray>(seulement pour les admins)."), null);
        configToggle(22, Material.NOTE_BLOCK, "Son de notification", KEY + "notify.sound", true,
                List.of("<gray>Petit son quand une candidature arrive."), null);

        // ── Accueil ──
        label(28, Material.FIREWORK_ROCKET, "<" + ApplicationManager.GREEN + "><bold>Accueil des acceptés",
                "<gray>Quand tu acceptes un joueur, il reprend là", "<gray>où il s'était arrêté (ou au point de sa", "<gray>faction s'il est nouveau).");
        configToggle(30, Material.NAME_TAG, "Title « BIENVENUE »", KEY + "accepted.title", true,
                List.of("<gray>Gros titre et son pour le joueur accepté."), null);
        configToggle(31, Material.FIREWORK_STAR, "Feux d'artifice", KEY + "accepted.fireworks", true,
                List.of("<gray>Quelques feux d'artifice autour de lui", "<gray>(sans dégâts)."), null);
        configToggle(32, Material.GOAT_HORN, "Annonce au serveur", KEY + "accepted.announce", true,
                List.of("<gray>« X rejoint l'aventure ! » dans le chat,", "<gray>avec sa faction."), null);

        // ── Refus & faction ──
        label(37, Material.CLOCK, "<" + ApplicationManager.PINK + "><bold>Refus & factions");
        configNumber(39, Material.REDSTONE, "<red><bold>Refus automatique", List.of("<gray>Après une réponse éliminatoire, délai", "<gray>avant de pouvoir recandidater", "<gray>(0 = tout de suite)."),
                KEY + "auto-refuse-hours", 24, 0, 720, 1, " h", null);
        configNumber(40, Material.CLOCK, "<gold><bold>Délai de refus par défaut", List.of("<gray>Proposé quand tu refuses une", "<gray>candidature (et pour /xsmp candidatures refuser)."),
                KEY + "default-refuse-hours", 24, 1, 720, 1, " h", null);
        configText(41, Material.WRITABLE_BOOK, "<" + ApplicationManager.GREEN + "><bold>Préfixe du chat de faction",
                List.of("<gray>Un message qui commence par ce", "<gray>préfixe part dans le chat de faction."), KEY + "faction-chat-prefix", apps.factionChatPrefix(),
                "<white>Nouveau préfixe du chat de faction ? <gray>(ex : !, @, #)");

        // ── Bas ──
        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS)));
        set(49, Items.item(Material.SPYGLASS, "<" + ApplicationManager.BLUE + "><bold>Aperçu du formulaire", "<gray>Ce que voit un candidat dans le chat.", "", "<yellow>▸ Clic"),
                click -> {
                    closeLater();
                    apps.preview(viewer);
                });
        set(8, fr.slipers.xsmp.web.WebEditor.button(), click -> {
            closeLater();
            plugin.webEditor().open(viewer);
        });
        set(53, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }
}
