package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.util.Text;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Commandes des joueurs (menu vanilla) : une commande coupée ne marche plus et disparaît de l'autocomplétion. */
public final class CommandsMenu extends Screen {

    public CommandsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<aqua><bold>Commandes des joueurs";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.PLAYERS);
    }

    @Override
    protected void build() {
        text("<gray>Chaque commande marche en raccourci (<white>/coords</white>) ou via <white>/xsmp coords</white>.",
                "<gray>Coupée, elle ne marche plus pour personne. <dark_gray>Les commandes admin restent actives.");
        PlayerCommands commands = plugin.commands();
        for (PlayerCommands.Entry e : commands.entries()) {
            boolean enabled = commands.isEnabled(e);
            String usage = e.usage().isEmpty() ? "" : " " + e.usage();
            List<String> desc = new ArrayList<>();
            desc.add("<gray>" + e.description());
            desc.add("<white>" + Text.escape("/" + e.id() + usage));
            if (!e.aliases().isEmpty()) {
                desc.add("<dark_gray>Alias : <gray>" + Text.escape("/" + String.join(", /", e.aliases())));
            }
            desc.add("<dark_gray>Permission : <gray>" + e.permission());
            toggle(Icon.of(e.icon()), "<white>/" + e.id(), enabled, desc, value -> {
                commands.setEnabled(e, value);
                plugin.getLogger().info(viewer.getName() + (value ? " a activé " : " a désactivé ") + "/" + e.id() + ".");
            });
        }
    }
}
