package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.data.Whitelist;
import fr.slipers.xsmp.util.Durations;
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

/** Whitelist des horaires (menu vanilla) : les joueurs autorisés quand le serveur est fermé. */
public final class WhitelistMenu extends Screen {

    private static final int PER_PAGE = 20;
    /** Pseudos Java (3-16) + préfixes Bedrock courants (. ou *). */
    public static final Pattern NAME = Pattern.compile("^[.*]?[A-Za-z0-9_]{2,16}$");

    private final int page;

    public WhitelistMenu(XSMPPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
    }

    @Override
    protected String title() {
        return "<green><bold>Whitelist <reset><gray>(" + plugin.data().whitelist().size() + ")";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.SERVER);
    }

    @Override
    protected void build() {
        List<Whitelist.Entry> entries = plugin.data().whitelist().entries();
        int pages = pages(entries.size(), PER_PAGE);
        int current = Math.min(page, pages - 1);
        text("<gray>Ces joueurs peuvent se connecter même quand le serveur est fermé."
                + (plugin.getConfig().getBoolean("access.ops-bypass", true) ? " <dark_gray>Les ops ont toujours accès." : ""));
        if (pages > 1) {
            text("<dark_gray>Page " + (current + 1) + " / " + pages);
        }
        button(Icon.of(Material.OAK_SIGN), "<green>＋ Ajouter par pseudo", List.of("<gray>Un ou plusieurs pseudos, séparés", "<gray>par des espaces ou des virgules."),
                () -> askText("Ajouter à la whitelist", List.of("<gray>Pseudo(s) à ajouter :"), "", 200, 1, input -> {
                    if (input.isBlank()) {
                        return "Écris au moins un pseudo.";
                    }
                    addNames(plugin, viewer, input);
                    return null;
                }));
        button(Icon.head(viewer.getUniqueId()), "<green>＋ Joueur connecté", List.of("<gray>Choisis parmi les joueurs en ligne."),
                () -> new OnlinePlayersMenu(plugin, viewer).open());
        for (Whitelist.Entry e : slice(entries, current, PER_PAGE)) {
            Player online = e.uuid() != null ? Bukkit.getPlayer(e.uuid()) : Bukkit.getPlayerExact(e.name());
            List<String> tip = new ArrayList<>();
            tip.add(online != null ? "<green>● En ligne" : "<gray>● Hors ligne");
            tip.add("<gray>Ajouté par <white>" + Text.escape(e.addedBy()));
            tip.add("<gray>le <white>" + Durations.formatAbsolute(Instant.ofEpochMilli(e.addedAt()).atZone(plugin.access().zone())));
            if (e.uuid() == null) {
                tip.add("<dark_gray>(pas encore connecté depuis l'ajout)");
            }
            tip.add("");
            tip.add("<red>▸ Clic : retirer de la whitelist");
            String name = e.name();
            button(e.uuid() != null ? Icon.head(e.uuid()) : Icon.of(Material.PLAYER_HEAD), (online != null ? "<green>" : "<white>") + Text.escape(name), tip,
                    () -> confirm("Retirer " + Text.escape(name) + " ?", List.of("<gray>Il ne pourra plus se connecter quand le serveur est fermé."),
                            "<red>Retirer", () -> {
                                if (plugin.data().whitelist().remove(name)) {
                                    plugin.data().save();
                                    plugin.getLogger().info(viewer.getName() + " a retiré " + name + " de la whitelist.");
                                }
                                new WhitelistMenu(plugin, viewer, current).done(Text.escape(name) + " a été retiré de la whitelist.");
                            }));
        }
        pager(current, pages, p -> new WhitelistMenu(plugin, viewer, p).open());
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
