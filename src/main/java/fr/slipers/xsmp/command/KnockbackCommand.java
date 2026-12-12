package fr.slipers.xsmp.command;

import fr.slipers.xsmp.feature.BigKnockback;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** /kb &lt;0-255&gt; : met Recul à ce niveau sur l'objet tenu (main vide : donne un bâton). */
public final class KnockbackCommand implements TabExecutor {

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player p)) {
            Text.send(sender, "<prefix><red>Réservé aux joueurs.");
            return true;
        }
        ItemStack held = p.getInventory().getItemInMainHand();
        int level = args.length < 1 ? -1 : parse(args[0]);
        if (level < 0) {
            int now = held.getEnchantmentLevel(Enchantment.KNOCKBACK);
            Text.send(p, "<prefix><gray>Usage : <white>/" + label + " 0-" + BigKnockback.MAX_LEVEL + "</white> avec l'arme en main (main vide : donne un bâton)."
                    + (now > 0 ? " Recul actuel : <white>" + now + "</white>." : ""));
            return true;
        }
        if (level == 0) {
            if (held.isEmpty() || !held.containsEnchantment(Enchantment.KNOCKBACK)) {
                Text.send(p, "<prefix><gray>Cet objet n'a pas Recul.");
                return true;
            }
            held.removeEnchantment(Enchantment.KNOCKBACK);
            Text.send(p, "<prefix><green>✔ Recul enlevé de l'objet tenu.");
            return true;
        }
        if (held.isEmpty()) {
            ItemStack stick = new ItemStack(Material.STICK);
            stick.editMeta(m -> m.displayName(Text.noItalic(Text.mm("<gradient:#ffb347:#ff5e62><bold>Bâton de recul</bold></gradient>"))));
            stick.addUnsafeEnchantment(Enchantment.KNOCKBACK, level);
            p.getInventory().setItemInMainHand(stick);
        } else {
            held.addUnsafeEnchantment(Enchantment.KNOCKBACK, level);
        }
        Text.send(p, "<prefix><green>✔ <white>Recul " + level + "</white> sur l'objet tenu.</green> <gray>Tape un joueur pour l'envoyer valser."
                + (level > 2 ? " <dark_gray>(dans les mains d'un non-admin : Recul II)" : ""));
        return true;
    }

    /** Niveau de 0 à 255, ou -1 si ce n'en est pas un. */
    static int parse(String arg) {
        if (arg.equalsIgnoreCase("max")) {
            return BigKnockback.MAX_LEVEL;
        }
        try {
            int level = Integer.parseInt(arg);
            return level >= 0 && level <= BigKnockback.MAX_LEVEL ? level : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return args.length == 1 ? XsmpCommand.filter(List.of("255", "100", "50", "10", "0"), args[0]) : List.of();
    }
}
