package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.gui.ClaimMenu;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** /claim : menu de son territoire ; /claim selection, /claim livre, /claim bords, /claim autoriser|retirer|autorises. */
public final class ClaimCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public ClaimCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            Text.send(sender, "<prefix><red>Commande réservée aux joueurs (admins : /xsmp claims, /xsmp rituel).");
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "selection", "sélection", "compas" -> new ClaimMenu.SelectionScreen(plugin, p).open();
            case "livre", "book", "traite", "traité" -> plugin.ritual().giveBook(p);
            case "bords", "bordures", "voir" -> plugin.claims().showBorders(p);
            case "suivi", "suivre", "statut" -> new ClaimMenu.PendingScreen(plugin, p).open();
            case "autoriser", "trust", "ajouter" -> trust(p, label, args, true);
            case "retirer", "untrust", "enlever" -> trust(p, label, args, false);
            case "autorises", "autorisés", "trustlist" -> listTrusted(p, label);
            case "discussion", "messages", "admins" -> new ClaimMenu.Discussion(plugin, p, "").open();
            case "demander", "demande", "ici" -> Text.send(p, "<prefix><gray>Les territoires s'obtiennent par le <#ffd27f>rituel de l'Étoile</#ffd27f>, "
                    + "puis se choisissent au Compas du Géomètre. <dark_gray>(/" + label + " livre pour le Traité de l'Arpenteur)");
            default -> new ClaimMenu(plugin, p).open();
        }
        return true;
    }

    /** /claim autoriser|retirer <joueur> : qui peut casser et poser des blocs dans ton territoire. */
    private void trust(Player p, String label, String[] args, boolean add) {
        ClaimManager claims = plugin.claims();
        String owner = claims.ownerOf(p);
        if (claims.size(owner) == 0) {
            Text.send(p, "<prefix><red>Tu n'as pas encore de territoire.");
            return;
        }
        if (args.length < 2) {
            Text.send(p, "<prefix><gray>Usage : <white>/" + label + " " + (add ? "autoriser" : "retirer") + " <joueur></white>");
            return;
        }
        OfflinePlayer target = find(args[1], add ? null : claims.trusted(owner));
        if (target == null) {
            Text.send(p, "<prefix><red>Joueur inconnu : <white>" + Text.escape(args[1]) + "</white>.");
            return;
        }
        String name = Text.escape(Objects.requireNonNullElse(target.getName(), args[1]));
        if (add) {
            if (target.getUniqueId().equals(p.getUniqueId()) || claims.isMember(target.getUniqueId(), owner)) {
                Text.send(p, "<prefix><gray>" + name + " fait déjà partie de ton territoire.");
            } else if (!claims.trust(owner, target.getUniqueId())) {
                Text.send(p, "<prefix><gray>" + name + " est déjà autorisé.");
            } else {
                Text.send(p, "<prefix><green>✔ <white>" + name + "</white> peut casser et poser des blocs dans ton territoire.");
                if (target.getPlayer() != null) {
                    Text.send(target.getPlayer(), "<prefix><gray>Tu peux casser et poser des blocs dans le territoire de " + claims.ownerTag(owner) + "<gray>.");
                }
            }
        } else if (!claims.untrust(owner, target.getUniqueId())) {
            Text.send(p, "<prefix><gray>" + name + " n'était pas autorisé.");
        } else {
            Text.send(p, "<prefix><green>✔ <white>" + name + "</white> ne peut plus toucher aux blocs de ton territoire.");
        }
    }

    private void listTrusted(Player p, String label) {
        ClaimManager claims = plugin.claims();
        List<String> names = claims.trusted(claims.ownerOf(p)).stream().map(claims::playerName).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        Text.send(p, names.isEmpty()
                ? "<prefix><gray>Personne n'est autorisé. <dark_gray>(/" + label + " autoriser <joueur>)"
                : "<prefix><gray>Autorisés à casser et poser : <white>" + Text.escape(String.join(", ", names)));
    }

    /** Un joueur en ligne, déjà venu, ou parmi ceux de la liste (pour retirer quelqu'un qui ne vient plus). */
    private OfflinePlayer find(String name, java.util.Set<UUID> among) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        if (among != null) {
            for (UUID id : among) {
                if (name.equalsIgnoreCase(plugin.claims().playerName(id))) {
                    return Bukkit.getOfflinePlayer(id);
                }
            }
        }
        OfflinePlayer known = Bukkit.getOfflinePlayerIfCached(name);
        return known != null && known.hasPlayedBefore() ? known : null;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 2 && sender instanceof Player p) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            String a = args[1].toLowerCase(Locale.ROOT);
            List<String> names = switch (sub) {
                case "autoriser", "trust", "ajouter" -> Bukkit.getOnlinePlayers().stream().filter(o -> o != p).map(Player::getName).toList();
                case "retirer", "untrust", "enlever" -> plugin.claims().trusted(plugin.claims().ownerOf(p)).stream().map(plugin.claims()::playerName).toList();
                default -> List.of();
            };
            return names.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(a)).toList();
        }
        if (args.length != 1) {
            return List.of();
        }
        String a = args[0].toLowerCase(Locale.ROOT);
        return List.of("selection", "suivi", "discussion", "livre", "bords", "autoriser", "retirer", "autorises").stream().filter(s -> s.startsWith(a)).toList();
    }
}
