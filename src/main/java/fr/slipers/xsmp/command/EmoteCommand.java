package fr.slipers.xsmp.command;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.cosmetic.Emote;
import fr.slipers.xsmp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** {@code /emote} : choisir une émote ; {@code /emote danser} : la jouer tout de suite ; {@code /assis} : s'asseoir. */
public final class EmoteCommand implements TabExecutor {

    private final XSMPPlugin plugin;

    public EmoteCommand(XSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Commande réservée aux joueurs.");
            return true;
        }
        if (plugin.emotes() == null) {
            Text.send(p, "<prefix><gray>Les émotes, c'est sur le SMP.");
            return true;
        }
        String word = args.length > 0 ? String.join("", args) : Emote.parse(label) != null ? label : "";
        String no;
        if (word.isEmpty()) {
            no = plugin.worldMenus().openEmotes(p);
        } else {
            Emote e = Emote.parse(word);
            no = e == null ? "Émotes : <white>" + String.join("</white>, <white>", Arrays.stream(Emote.values()).map(Emote::id).toList()) + "</white>." : plugin.emotes().play(p, e);
        }
        if (no != null) {
            Text.send(p, "<prefix><gray>" + no);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        String start = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
        return args.length > 1 ? List.of() : Arrays.stream(Emote.values()).map(Emote::id).filter(s -> s.startsWith(start)).toList();
    }
}
