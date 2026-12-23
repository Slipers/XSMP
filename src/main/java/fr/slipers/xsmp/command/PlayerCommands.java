package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Commandes "joueurs" du plugin : accessibles en raccourci (/coords) et en sous-commande (/xsmp coords),
 * activables / désactivables depuis le GUI. Masque les doublons /xsmp:... de l'autocomplétion.
 */
public final class PlayerCommands implements Listener {

    public record Entry(String id, List<String> aliases, Material icon, String description, String usage,
                        String permission, TabExecutor executor) {

        public boolean matches(String input) {
            String s = input.toLowerCase(Locale.ROOT);
            return id.equals(s) || aliases.contains(s);
        }
    }

    private final XSMPPlugin plugin;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public PlayerCommands(XSMPPlugin plugin) {
        this.plugin = plugin;
        add(new Entry("coords", List.of("coord", "pos"), Material.COMPASS, "Partage ta position dans le chat (ou en privé)",
                "[joueur]", "xsmp.coords", new CoordsCommand()));
        add(new Entry("playtime", List.of("pt", "tempsdejeu"), Material.CLOCK, "Temps de jeu et classement",
                "[joueur|top]", "xsmp.playtime", new PlaytimeCommand(plugin)));
        add(new Entry("stats", List.of("stat", "statistiques"), Material.WRITABLE_BOOK, "Stats de survie d'un joueur en ligne",
                "[joueur]", "xsmp.stats", new StatsCommand(plugin)));
        add(new Entry("noel", List.of("noël", "christmas"), Material.SPRUCE_SAPLING, "Compte à rebours de Noël et ton cadeau du jour",
                "", "xsmp.noel", new NoelCommand(plugin)));
        add(new Entry("seen", List.of("vu"), Material.SPYGLASS, "Dernière connexion d'un joueur",
                "<joueur>", "xsmp.seen", new SeenCommand(plugin)));
        add(new Entry("afk", List.of(), Material.WHITE_BED, "Passer en AFK (ou en sortir)",
                "", "xsmp.afk", new AfkCommand(plugin)));
        add(new Entry("mort", List.of("death", "lastdeath"), Material.SKELETON_SKULL, "Coordonnées de ta dernière mort, classement des morts",
                "[top]", "xsmp.death", new DeathCommand(plugin)));
        add(new Entry("emojis", List.of("emoji"), Material.SUNFLOWER, "Liste des emojis du chat",
                "", "xsmp.emojis", new EmojisCommand(plugin)));
        add(new Entry("annonce", List.of("announcement", "announce"), Material.GOAT_HORN, "Grosse annonce à tout le serveur (admins)",
                "<message>", "xsmp.announce", new AnnounceCommand(plugin)));
        add(new Entry("vanish", List.of("v"), Material.GLASS, "Devenir invisible pour les joueurs (admins)",
                "[joueur|list]", "xsmp.vanish", new VanishCommand(plugin)));
        add(new Entry("restartwhen", List.of("redemarrage"), Material.RECOVERY_COMPASS, "Heure du prochain redémarrage du serveur",
                "", "xsmp.restartwhen", new RestartWhenCommand(plugin)));
        add(new Entry("invsee", List.of("inv", "voirinv"), Material.CHEST_MINECART, "Inventaire complet d'un joueur : voir, modifier, copier, vider (admins)",
                "[joueur] [ender|copier|vider|rendre]", "xsmp.invsee", new InvseeCommand(plugin)));
        add(new Entry("kb", List.of("knockback", "recul"), Material.STICK, "Recul jusqu'au niveau 255 sur l'objet tenu (admins)",
                "<0-255>", "xsmp.knockback", new KnockbackCommand()));
        add(new Entry("disguise", List.of("diguise", "deguisement", "deguise"), Material.ZOMBIE_HEAD, "Se déguiser en mob ou en joueur (admins)",
                "<mob|joueur|off>", "xsmp.disguise", new DisguiseCommand(plugin)));
        add(new Entry("ami", List.of("amis", "friend", "friends"), Material.POPPY, "Tes amis : demandes, liste, paix, barre de localisation",
                "[ajouter|accepter|refuser|retirer|liste|paix|localisation] [joueur]", "xsmp.friends", new FriendCommand(plugin)));
        add(new Entry("lobby", List.of("hub"), Material.COMPASS, "Aller au lobby du réseau",
                "", "xsmp.network", new NetworkCommand(plugin, true)));
        add(new Entry("serveur", List.of("smp", "survie", "servers", "serveurs"), Material.GRASS_BLOCK, "Aller sur le SMP (réseau)",
                "[serveur]", "xsmp.network", new NetworkCommand(plugin, false)));
        add(new Entry("duel", List.of("duels", "defi", "defier", "1v1"), Material.IRON_SWORD, "Duels au lobby : défier, regarder, file d'attente",
                "<joueur> [kit] [1|3|5]", "xsmp.duel", new DuelCommand(plugin)));
        add(new Entry("donjon", List.of("donjons", "dungeon"), Material.TRIAL_SPAWNER, "Donjons : des manches, un boss, un trésor, seul ou à plusieurs",
                "[inviter|rejoindre|quitter] [joueur]", "xsmp.dungeon", new DungeonCommand(plugin)));
        add(new Entry("minijeux", List.of("minijeu", "mj"), Material.FEATHER, "Mini-jeux au lobby : Spleef, TNT Run, parkour, élytres",
                "[rejoindre|inviter|quitter] [joueur]", "xsmp.minijeux", new MiniCommand(plugin)));
        add(new Entry("doom", List.of(), Material.NETHERITE_HELMET, "L'armure de Doom : son histoire, sa forge, l'épreuve",
                "[journal|trone|epreuve]", "xsmp.dungeon", new DoomCommand(plugin)));
        add(new Entry("faction", List.of("f", "factions", "quetes"), Material.WHITE_BANNER, "Ta faction : quêtes communes, niveaux, coffre",
                "[quetes|membres|niveaux|classement|coffre]", "xsmp.faction", new FactionCommand(plugin)));
        add(new Entry("emote", List.of("emotes", "émote", "assis", "danse", "danser", "saluer"), Material.NOTE_BLOCK, "S'asseoir, saluer, applaudir, danser",
                "[" + String.join("|", java.util.Arrays.stream(fr.slipers.xsmp.cosmetic.Emote.values()).map(fr.slipers.xsmp.cosmetic.Emote::id).toList()) + "]", "xsmp.emote", new EmoteCommand(plugin)));
        add(new Entry("musee", List.of("musée", "museum"), Material.GOLD_INGOT, "Visiter le musée : le premier à avoir trouvé chaque objet rare",
                "", "xsmp.dungeon", new MuseumCommand(plugin)));
        add(new Entry("msg", List.of("tell", "w", "m", "mp", "whisper"), Material.PAPER, "Message privé à un joueur",
                "<joueur> <message>", "xsmp.msg", plugin.messages().msg()));
        add(new Entry("r", List.of("reply", "rep"), Material.PAPER, "Répondre au dernier message privé",
                "<message>", "xsmp.msg", plugin.messages().reply()));
        add(new Entry("ignorer", List.of("ignore"), Material.BARRIER, "Ne plus recevoir les messages ni les demandes d'ami d'un joueur",
                "[joueur]", "xsmp.msg", plugin.messages().ignore()));
        add(new Entry("sus", List.of("suspect", "anticheat"), Material.SPYGLASS, "Test de suspicion de triche sur un joueur (admins)",
                "<joueur> [secondes]", "xsmp.sus", new SusCommand(plugin)));
        add(new Entry("vocab", List.of("vocabulaire", "quiz"), Material.WRITABLE_BOOK, "Jeu de vocabulaire : question en cours, classement",
                "[top]", "xsmp.vocab", new VocabCommand(plugin)));
        add(new Entry("parametres", List.of("parametre", "settings", "options", "reglages"), Material.COMPARATOR,
                "Tes paramètres de jeu : chat, notifications, affichage...", "", "xsmp.settings", new SettingsCommand(plugin)));
        add(new Entry("profile", List.of("profil", "profils", "profiles"), Material.ARMOR_STAND,
                "Profils d'inventaire : changer, créer, sauvegarder (admins)", "[nom|sauver]", "xsmp.profile", new ProfileCommand(plugin)));
        add(new Entry("carte", List.of("map", "dynmap", "maps"), Material.FILLED_MAP,
                "Ta carte web : seulement ce que tu as exploré", "[nouveau]", "xsmp.map", new MapCommand(plugin)));
        add(new Entry("claim", List.of("territoire", "terrain"), Material.GREEN_BANNER,
                "Territoire de ta faction : demander un chunk, voir les bords, autoriser un joueur", "[demander|bords|autoriser|retirer|autorises] [joueur]", "xsmp.claim", new ClaimCommand(plugin)));
        add(new Entry("reglement", List.of("regles", "rules"), Material.WRITTEN_BOOK,
                "Relire le règlement du serveur", "", "xsmp.rules", new RulesCommand(plugin)));
        add(new Entry("home", List.of("maison"), Material.RED_BED,
                "Se téléporter à un de ses homes", "[nom]", "xsmp.home", new HomeCommand(plugin, HomeCommand.Mode.HOME)));
        add(new Entry("homes", List.of("maisons", "listhomes"), Material.WHITE_BED,
                "Menu de ses homes : y aller, en poser, les gérer", "", "xsmp.home", new HomeCommand(plugin, HomeCommand.Mode.LIST)));
        add(new Entry("sethome", List.of("addhome", "createhome"), Material.LIME_BED,
                "Poser un home là où on est (ou le déplacer)", "[nom]", "xsmp.home", new HomeCommand(plugin, HomeCommand.Mode.SET)));
        add(new Entry("delhome", List.of("deletehome", "removehome", "rmhome"), Material.BARRIER,
                "Supprimer un de ses homes", "<nom>", "xsmp.home", new HomeCommand(plugin, HomeCommand.Mode.DELETE)));
        add(new Entry("setspawnpoint", List.of("setspawn", "setworldspawnpoint"), Material.RESPAWN_ANCHOR,
                "Poser le spawn du serveur là où tu es (admins)", "", "xsmp.setspawn", new SetSpawnCommand()));
    }

    private void add(Entry entry) {
        entries.put(entry.id(), entry);
    }

    public Collection<Entry> entries() {
        return entries.values();
    }

    public Entry find(String input) {
        for (Entry e : entries.values()) {
            if (e.matches(input)) {
                return e;
            }
        }
        return null;
    }

    public boolean isEnabled(Entry entry) {
        return !plugin.data().disabledCommands().contains(entry.id());
    }

    public void setEnabled(Entry entry, boolean enabled) {
        if (enabled) {
            plugin.data().disabledCommands().remove(entry.id());
        } else {
            plugin.data().disabledCommands().add(entry.id());
        }
        plugin.data().save();
        // Met à jour l'autocomplétion de tout le monde
        Bukkit.getOnlinePlayers().forEach(Player::updateCommands);
    }

    /** Enregistre les raccourcis (/coords...) déclarés dans plugin.yml. */
    public void registerShortcuts() {
        for (Entry e : entries.values()) {
            PluginCommand command = plugin.getCommand(e.id());
            if (command == null) {
                plugin.getLogger().severe("Commande absente de plugin.yml : " + e.id());
                continue;
            }
            TabExecutor wrapper = new TabExecutor() {
                @Override
                public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
                    return execute(e, sender, cmd, label, args);
                }

                @Override
                public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String alias, @NotNull String[] args) {
                    return complete(e, sender, cmd, alias, args);
                }
            };
            command.setExecutor(wrapper);
            command.setTabCompleter(wrapper);
        }
    }

    public boolean canUse(CommandSender sender, Entry entry) {
        return isEnabled(entry) && sender.hasPermission(entry.permission());
    }

    public boolean execute(Entry entry, CommandSender sender, Command command, String label, String[] args) {
        if (!isEnabled(entry)) {
            Text.send(sender, "<prefix><red>La commande <white>/" + entry.id() + "</white> est désactivée sur ce serveur.");
            return true;
        }
        if (!sender.hasPermission(entry.permission())) {
            Text.send(sender, "<prefix><red>Tu n'as pas la permission d'utiliser cette commande.");
            return true;
        }
        return entry.executor().onCommand(sender, command, label, args);
    }

    public List<String> complete(Entry entry, CommandSender sender, Command command, String alias, String[] args) {
        if (!canUse(sender, entry)) {
            return List.of();
        }
        List<String> result = entry.executor().onTabComplete(sender, command, alias, args);
        return result == null ? List.of() : result;
    }

    /** Masque /xsmp:... et les commandes désactivées de la liste envoyée au client. */
    @EventHandler
    public void onCommandSend(PlayerCommandSendEvent event) {
        String namespace = plugin.getName().toLowerCase(Locale.ROOT) + ":";
        event.getCommands().removeIf(c -> c.startsWith(namespace));
        List<String> hidden = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (!canUse(event.getPlayer(), e)) {
                hidden.add(e.id());
                hidden.addAll(e.aliases());
            }
        }
        event.getCommands().removeAll(hidden);
    }
}
