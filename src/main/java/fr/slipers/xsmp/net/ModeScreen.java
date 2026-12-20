package fr.slipers.xsmp.net;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.gui.Icon;
import fr.slipers.xsmp.gui.Screen;
import org.bukkit.entity.Player;

import java.util.List;

/** Premier lancement de XSMP sur un serveur : l'admin dit si c'est le lobby ou la survie. */
public final class ModeScreen extends Screen {

    public ModeScreen(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<#ff6b9d><bold>XSMP</bold></#ff6b9d> <gray>· premier lancement";
    }

    @Override
    protected boolean escapable() {
        return false;
    }

    @Override
    protected void build() {
        text("<white>Ce serveur est :", "<gray>XSMP s'adapte à son rôle. Changeable plus tard avec <white>/xsmp mode</white> (puis un redémarrage).");
        button(Icon.block("grass_block"), "<green>La survie (SMP)", List.of(
                "<gray>Le serveur de jeu : horaires, candidatures,",
                "<gray>claims, rituels, coffres de mort..."), () -> pick(Network.Mode.SURVIVAL));
        button(Icon.block("crying_obsidian"), "<light_purple>Le lobby", List.of(
                "<gray>L'entrée du réseau : menu plein écran,",
                "<gray>choix des serveurs, amis, duels."), () -> pick(Network.Mode.LOBBY));
    }

    private void pick(Network.Mode mode) {
        close();
        String error = plugin.chooseMode(mode);
        if (error != null) {
            viewer.sendMessage(error);
        }
    }
}
