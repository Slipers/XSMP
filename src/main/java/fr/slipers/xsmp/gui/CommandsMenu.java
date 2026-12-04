package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Active / désactive les commandes joueurs (/coords, /afk...). Une commande désactivée disparaît de l'autocomplétion.
 */
public final class CommandsMenu extends Menu {

    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};

    public CommandsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 4;
    }

    @Override
    protected String title() {
        return "<dark_gray>Commandes des joueurs";
    }

    @Override
    protected void build() {
        PlayerCommands commands = plugin.commands();
        List<PlayerCommands.Entry> entries = new ArrayList<>(commands.entries());
        for (int i = 0; i < entries.size() && i < SLOTS.length; i++) {
            PlayerCommands.Entry e = entries.get(i);
            boolean enabled = commands.isEnabled(e);
            String usage = e.usage().isEmpty() ? "" : " " + e.usage();
            List<String> lore = new ArrayList<>();
            lore.add("<gray>" + e.description());
            lore.add("");
            lore.add("<dark_gray>Utilisation :");
            lore.add("<white>  " + Text.escape("/" + e.id() + usage));
            lore.add("<white>  " + Text.escape("/xsmp " + e.id() + usage));
            if (!e.aliases().isEmpty()) {
                lore.add("<dark_gray>Alias : <gray>" + Text.escape("/" + String.join(", /", e.aliases())));
            }
            lore.add("<dark_gray>Permission : <gray>" + e.permission());
            lore.add("");
            lore.add(enabled ? "<green><bold>✔ ACTIVÉE" : "<red><bold>✖ DÉSACTIVÉE");
            lore.add(enabled ? "<yellow>▸ Clic pour désactiver" : "<yellow>▸ Clic pour activer");
            String name = (enabled ? "<green><bold>/" : "<red><bold><st>/") + e.id();
            var item = Items.item(enabled ? e.icon() : Material.GRAY_DYE, name, lore);
            set(SLOTS[i], enabled ? Items.glow(item) : item, click -> {
                commands.setEnabled(e, !enabled);
                Text.send(viewer, "<prefix><gray>La commande <white>/" + e.id() + "</white> est maintenant "
                        + (!enabled ? "<green>activée</green>." : "<red>désactivée</red>."));
                plugin.getLogger().info(viewer.getName() + (!enabled ? " a activé " : " a désactivé ") + "/" + e.id() + ".");
                refresh();
            });
        }

        set(27, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.PLAYERS)));
        set(31, Items.item(Material.BOOK, "<yellow><bold>Commandes des joueurs",
                "<gray>Chaque commande marche en raccourci", "<gray>(<white>/coords</white>) ou via <white>/xsmp coords</white>.", "",
                "<gray>Désactivée, elle ne marche plus pour", "<gray>personne et disparaît de l'autocomplétion.",
                "<dark_gray>Les commandes admin (/xsmp ...) restent actives."));
    }
}
