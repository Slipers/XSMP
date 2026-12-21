package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.chat.ChatListener;
import fr.slipers.xsmp.feature.PlayerSettings;
import fr.slipers.xsmp.feature.PlayerSettings.Setting;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * /parametres (menu vanilla façon Donut SMP) : chaque joueur règle ce qu'il voit et entend.
 */
public final class PlayerSettingsMenu extends Screen {

    /** Une catégorie de paramètres et ses interrupteurs. */
    enum Group {
        CHAT("Chat", Material.OAK_SIGN, "#7fe7ff", "Mentions, morts, AFK."),
        NOTIFICATIONS("Notifications", Material.BELL, "#ffd23f", "Quiz, sons de fermeture."),
        DISPLAY("Affichage", Material.SPYGLASS, "#7bed9f", "Coordonnées, heure, décor du menu."),
        PRIVACY("Confidentialité", Material.ENDER_EYE, "#b87dff", "Dernière connexion, temps de jeu, cosmétiques.");

        final String label;
        final Material icon;
        final String color;
        final String hint;

        Group(String label, Material icon, String color, String hint) {
            this.label = label;
            this.icon = icon;
            this.color = color;
            this.hint = hint;
        }
    }

    record Option(Setting setting, Group group, Material icon, String name, List<String> description) {
    }

    static final List<Option> OPTIONS = List.of(
            new Option(Setting.MENTION_SOUND, Group.CHAT, Material.NOTE_BLOCK, "Son des mentions",
                    List.of("<gray>Un son quand quelqu'un écrit", "<gray>@ton pseudo dans le chat.")),
            new Option(Setting.JOIN_QUIT, Group.CHAT, Material.OAK_DOOR, "Connexions",
                    List.of("<gray>Les messages quand un joueur", "<gray>arrive ou part.")),
            new Option(Setting.DEATHS, Group.CHAT, Material.SKELETON_SKULL, "Messages de mort",
                    List.of("<gray>Les messages quand un joueur meurt.")),
            new Option(Setting.AFK, Group.CHAT, Material.WHITE_BED, "Messages AFK",
                    List.of("<gray>Les messages quand un joueur passe", "<gray>AFK ou revient.")),
            new Option(Setting.VOCAB, Group.NOTIFICATIONS, Material.WRITABLE_BOOK, "Quiz de vocabulaire",
                    List.of("<gray>Les questions du jeu de vocabulaire", "<gray>(chat, son et barre du haut).")),
            new Option(Setting.CLOSING_SOUNDS, Group.NOTIFICATIONS, Material.BELL, "Sons de fermeture",
                    List.of("<gray>Les sons des rappels avant la", "<gray>fermeture du serveur (les messages", "<gray>restent affichés).")),
            new Option(Setting.COORDS, Group.DISPLAY, Material.COMPASS, "Coordonnées",
                    List.of("<gray>Tes coordonnées et ta direction", "<gray>en bas de l'écran.")),
            new Option(Setting.CLOCK, Group.DISPLAY, Material.CLOCK, "Heure du jeu",
                    List.of("<gray>L'heure dans le jeu et le numéro", "<gray>du jour en bas de l'écran.")),
            new Option(Setting.SNOW, Group.DISPLAY, Material.SNOWBALL, "Neige de Noël",
                    List.of("<gray>Des flocons tombent autour de toi", "<gray>quand tu es dehors (période de Noël).")),
            new Option(Setting.MENU_INTRO, Group.DISPLAY, Material.MOSS_BLOCK, "Animation du menu",
                    List.of("<gray>La descente dans la grotte quand", "<gray>tu ouvres le menu (/parametres).", "<gray>Coupée : il s'ouvre tout de suite.")),
            new Option(Setting.MENU_DESERT, Group.DISPLAY, Material.SAND, "Décor désert",
                    List.of("<gray>Le menu (/parametres) s'ouvre dans", "<gray>une grotte de grès avec son oasis,", "<gray>au lieu de la grotte luxuriante.")),
            new Option(Setting.SEEN, Group.PRIVACY, Material.SPYGLASS, "Dernière connexion",
                    List.of("<gray>Les autres peuvent voir quand tu", "<gray>t'es connecté pour la dernière", "<gray>fois (/seen).")),
            new Option(Setting.PLAYTIME, Group.PRIVACY, Material.CLOCK, "Temps de jeu",
                    List.of("<gray>Les autres peuvent voir ton temps", "<gray>de jeu (/stats, /playtime) et tu", "<gray>apparais dans le classement.")),
            new Option(Setting.COSMETICS, Group.PRIVACY, Material.GOLDEN_HELMET, "Mes cosmétiques",
                    List.of("<gray>Tes cosmétiques se voient en jeu,", "<gray>même déguisé en mob. Coupé : plus", "<gray>personne ne les voit, toi compris.")));

    private final Screen back;

    /** {@code back} : écran du bouton « Retour » (null = bouton « Fermer »). */
    public PlayerSettingsMenu(XSMPPlugin plugin, Player viewer, Screen back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override
    protected String title() {
        return "<gradient:#ffb347:#ff5e62><bold>Paramètres</bold></gradient>";
    }

    @Override
    protected Screen back() {
        return back;
    }

    /** « Connexions » ne sert à rien tant que le serveur n'annonce pas les connexions. */
    private boolean useful(Option option) {
        return useful(plugin, option);
    }

    static boolean useful(XSMPPlugin plugin, Option option) {
        if (option.setting == Setting.MENU_DESERT) {
            // Au lobby, le décor est tiré au sort à chaque connexion
            return !plugin.isLobby();
        }
        if (option.setting == Setting.SNOW) {
            return plugin.christmas().active() && plugin.getConfig().getBoolean("christmas.snow", true);
        }
        return option.setting != Setting.JOIN_QUIT || ChatListener.joinQuitMessages(plugin);
    }

    private PlayerSettings settings() {
        return plugin.settings();
    }

    @Override
    protected void build() {
        text("<gray>Choisis une catégorie pour régler ton jeu.");
        for (Group g : Group.values()) {
            List<String> tip = new ArrayList<>();
            tip.add("<" + g.color + "><bold>" + g.label);
            tip.add("<gray>" + g.hint);
            tip.add("");
            for (Option o : OPTIONS) {
                if (o.group == g && useful(o)) {
                    boolean on = settings().get(viewer, o.setting);
                    tip.add((on ? "<green>✔ " : "<red>✖ ") + "<gray>" + o.name);
                }
            }
            tip.add("");
            tip.add("<yellow>▸ Clic pour régler");
            button(Icon.of(g.icon), "<" + g.color + ">" + g.label, tip, () -> new GroupScreen(g).open());
        }
        if (plugin.map().enabled() && viewer.hasPermission("xsmp.map")) {
            button(Icon.of(Material.FILLED_MAP), "<#7fe7ff>Ma carte", List.of(
                    "<gray>Ta carte web, avec seulement les zones", "<gray>que tu as explorées toi-même.",
                    "", "<gray>Chunks explorés : <white>" + plugin.map().exploredChunks(viewer), "", "<yellow>▸ Clic pour avoir le lien"), () -> {
                close();
                plugin.map().sendLink(viewer, false);
            });
        }
        if (plugin.profiles().allowed(viewer)) {
            button(Icon.of(Material.ARMOR_STAND), "<#7bed9f>Profils", List.of(
                    "<gray>Tes profils d'inventaire et le réglage", "<gray>de téléportation.",
                    "", "<gray>Profil actif : <white>" + Text.escape(plugin.profiles().activeName(viewer)), "", "<yellow>▸ Clic pour ouvrir"),
                    () -> new ProfilesMenu(plugin, viewer).open());
        }
        button(Icon.of(Material.AMETHYST_SHARD), "<#ff8c55>✨ Menu plein écran", List.of(
                "<gray>Le même menu en plein écran, avec un", "<gray>curseur : onglets Profil, Noël et", "<gray>Paramètres.",
                "", "<dark_gray>C'est celui de /parametres", "", "<yellow>▸ Clic pour l'ouvrir"), () -> {
            close();
            plugin.worldMenus().openOrClassic(viewer, "parametres");
        });
        if (viewer.hasPermission(Perms.ADMIN)) {
            boolean on = plugin.pickup().enabled(viewer);
            toggle(Icon.of(Material.HOPPER), "<#c8d6e5>Ramassage", on, List.of(
                    "<gray>Réglage admin : quand c'est coupé, tu", "<gray>ne ramasses plus rien au sol."), value -> plugin.pickup().set(viewer, value));
        }
    }

    private final class GroupScreen extends Screen {
        private final Group group;

        GroupScreen(Group group) {
            super(PlayerSettingsMenu.this.plugin, PlayerSettingsMenu.this.viewer);
            this.group = group;
        }

        @Override
        protected String title() {
            return "<gradient:#ffb347:#ff5e62><bold>Paramètres</bold></gradient> <dark_gray>• <" + group.color + ">" + group.label;
        }

        @Override
        protected Screen back() {
            return new PlayerSettingsMenu(plugin, viewer, PlayerSettingsMenu.this.back);
        }

        @Override
        protected void build() {
            text("<gray>" + group.hint, "<dark_gray>Clique sur un réglage pour l'activer ou le couper.");
            for (Option o : OPTIONS) {
                if (o.group == group && useful(o)) {
                    toggle(Icon.of(o.icon), "<white>" + o.name, settings().get(viewer, o.setting), o.description,
                            value -> settings().set(viewer.getUniqueId(), o.setting, value));
                }
            }
        }
    }
}
