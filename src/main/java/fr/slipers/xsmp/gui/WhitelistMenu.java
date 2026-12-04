package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Liste paginée de la whitelist.
 */
public final class WhitelistMenu extends Menu {

    private static final int PER_PAGE = 45;
    /** Pseudos Java (3-16) + préfixes Bedrock courants (. ou *). */
    public static final Pattern NAME = Pattern.compile("^[.*]?[A-Za-z0-9_]{2,16}$");

    private final int page;

    public WhitelistMenu(XSMPPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<dark_gray>Whitelist <gray>(" + plugin.data().whitelist().size() + ")";
    }

    @Override
    protected void build() {
        List<Whitelist.Entry> entries = plugin.data().whitelist().entries();
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        int current = Math.min(page, pages - 1);

        for (int slot = 0; slot < PER_PAGE; slot++) {
            clear(slot);
        }
        for (int i = 0; i < PER_PAGE; i++) {
            int idx = current * PER_PAGE + i;
            if (idx >= entries.size()) {
                break;
            }
            Whitelist.Entry e = entries.get(idx);
            Player online = e.uuid() != null ? Bukkit.getPlayer(e.uuid()) : Bukkit.getPlayerExact(e.name());
            List<String> lore = new ArrayList<>();
            lore.add(online != null ? "<green>● En ligne" : "<gray>● Hors ligne");
            lore.add("<gray>Ajouté par <white>" + Text.escape(e.addedBy()));
            lore.add("<gray>le <white>" + Durations.formatAbsolute(Instant.ofEpochMilli(e.addedAt()).atZone(plugin.access().zone())));
            if (e.uuid() == null) {
                lore.add("<dark_gray>(pas encore connecté depuis l'ajout)");
            }
            lore.add("");
            lore.add("<red>▸ Clic droit : retirer de la whitelist");
            String name = e.name();
            set(i, Items.head(e.uuid(), name, "<white><bold>" + Text.escape(name), lore), click -> {
                if (!click.isRightClick()) {
                    return;
                }
                if (plugin.data().whitelist().remove(name)) {
                    plugin.data().save();
                    Text.send(viewer, "<prefix><gray><white>" + Text.escape(name) + "</white> a été retiré de la whitelist.");
                    plugin.getLogger().info(viewer.getName() + " a retiré " + name + " de la whitelist.");
                }
                refresh();
            });
        }

        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.SERVER)));
        if (current > 0) {
            set(47, Items.item(Material.SPECTRAL_ARROW, "<yellow>◀ Page précédente"), click -> navigate(new WhitelistMenu(plugin, viewer, current - 1)));
        }
        set(48, Items.item(Material.PLAYER_HEAD, "<green><bold>+ Joueur connecté",
                        "<gray>Choisis parmi les joueurs en ligne.", "", "<yellow>▸ Clic pour ouvrir"),
                click -> navigate(new OnlinePlayersMenu(plugin, viewer)));

        List<String> info = new ArrayList<>();
        info.add("<gray>Ces joueurs peuvent se connecter");
        info.add("<gray>même quand le serveur est fermé.");
        if (plugin.getConfig().getBoolean("access.ops-bypass", true)) {
            info.add("<dark_gray>Les ops ont toujours accès.");
        }
        info.add("");
        info.add("<gray>Page <white>" + (current + 1) + "/" + pages);
        set(49, Items.item(Material.BOOK, "<yellow><bold>Whitelist : <white>" + entries.size() + " joueur(s)", info));

        set(50, Items.item(Material.OAK_SIGN, "<green><bold>+ Ajouter par pseudo",
                        "<gray>Tape un ou plusieurs pseudos dans le chat", "<gray>(séparés par des espaces ou des virgules).",
                        "", "<yellow>▸ Clic pour écrire"),
                click -> plugin.prompts().ask(viewer,
                        "<white>Tape le(s) <green>pseudo(s)</green> à ajouter à la whitelist :",
                        input -> {
                            addNames(plugin, viewer, input);
                            new WhitelistMenu(plugin, viewer, current).open();
                        },
                        () -> new WhitelistMenu(plugin, viewer, current).open()));

        if (current < pages - 1) {
            set(51, Items.item(Material.SPECTRAL_ARROW, "<yellow>Page suivante ▶"), click -> navigate(new WhitelistMenu(plugin, viewer, current + 1)));
        }
    }

    /** Ajoute une liste de pseudos (utilisé par le GUI et la commande). */
    public static void addNames(XSMPPlugin plugin, CommandSender by, String input) {
        for (String raw : input.split("[\\s,;]+")) {
            String name = raw.trim();
            if (name.isEmpty()) {
                continue;
            }
            if (!NAME.matcher(name).matches()) {
                Text.send(by, "<prefix><red>Pseudo invalide : <white>" + Text.escape(name));
                continue;
            }
            UUID uuid = null;
            String realName = name;
            Player online = Bukkit.getPlayerExact(name);
            if (online != null) {
                uuid = online.getUniqueId();
                realName = online.getName();
            } else {
                OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
                if (cached != null && cached.getName() != null) {
                    uuid = cached.getUniqueId();
                    realName = cached.getName();
                }
            }
            if (plugin.data().whitelist().add(realName, uuid, by.getName())) {
                Text.send(by, "<prefix><green><white>" + Text.escape(realName) + "</white> ajouté à la whitelist."
                        + (uuid == null ? " <dark_gray>(sera reconnu à sa première connexion)" : ""));
                plugin.getLogger().info(by.getName() + " a ajouté " + realName + " à la whitelist.");
            } else {
                Text.send(by, "<prefix><yellow><white>" + Text.escape(realName) + "</white> est déjà dans la whitelist.");
            }
        }
        plugin.data().save();
    }
}
