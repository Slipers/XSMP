package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Réglages d'une faction (menu vanilla) : nom, couleur, tag, chat, point d'apparition, membres. */
public final class FactionMenu extends Screen {

    private final Faction faction;

    public FactionMenu(XSMPPlugin plugin, Player viewer, Faction faction) {
        super(plugin, viewer);
        this.faction = faction;
    }

    @Override
    protected String title() {
        return "<" + faction.color() + "><bold>⚑ " + Text.escape(faction.name()) + "</bold> <dark_gray>• <gray>Faction";
    }

    @Override
    protected Screen back() {
        return new FactionsMenu(plugin, viewer);
    }

    private void changed() {
        plugin.applications().factionChanged();
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        if (!apps.factions().contains(faction)) {
            text("<red>Cette faction a été supprimée.");
            return;
        }
        List<Application> members = apps.members(faction);
        List<String> names = new ArrayList<>();
        for (Application m : members.subList(0, Math.min(15, members.size()))) {
            names.add(Text.escape(m.name()));
        }
        text("<gray>Aperçu : <white>" + Text.escape(viewer.getName()) + " " + faction.tag(),
                "<gray>Membres (" + members.size() + ") : <white>" + (names.isEmpty() ? "<dark_gray>aucun" : String.join("<gray>, <white>", names))
                        + (members.size() > 15 ? " <dark_gray>... et " + (members.size() - 15) + (members.size() > 16 ? " autres" : " autre") : ""),
                faction.isWilderness() ? "<dark_gray>Joueurs en solo : pas de territoire, de chat ni de suppression."
                        : "<dark_gray>Ajoute un joueur ici, ou change sa faction depuis sa candidature.");

        button(Icon.of(Material.NAME_TAG), "<white>Renommer", List.of("<gray>Actuel : <" + faction.color() + ">" + Text.escape(faction.name())),
                () -> askText("Renommer la faction", List.of("<gray>Nouveau nom de la faction :"), faction.name(), 24, 1, input -> {
                    String name = input.strip();
                    if (name.isEmpty()) {
                        return "Le nom ne peut pas être vide.";
                    }
                    faction.name(name);
                    changed();
                    return null;
                }));
        button(Icon.of(faction.wool()), "<" + faction.color() + ">Couleur", List.of("<gray>Couleur du tag et du nom.", "", "<yellow>▸ Clic pour choisir"),
                () -> new ColorScreen().open());
        toggle(Icon.of(Material.OAK_HANGING_SIGN), "<white>Tag visible par tous", faction.tagVisible(), faction.tagVisible()
                ? List.of("<gray>Le tag " + faction.tag() + " <gray>est affiché après", "<gray>le pseudo (tab list, tête, chat).")
                : List.of("<gray>Personne ne voit la faction en jeu :", "<gray>elle n'apparaît que dans ce menu", "<gray>et dans les candidatures."), value -> {
            faction.tagVisible(value);
            changed();
        });
        if (!faction.isWilderness()) {
            toggle(Icon.of(Material.WRITABLE_BOOK), "<white>Chat de faction", faction.chat(), List.of("<gray>Un message qui commence par <white>"
                    + Text.escape(apps.factionChatPrefix()) + "</white>", "<gray>n'est lu que par les membres", "<gray>(et les admins)."), value -> {
                faction.chat(value);
                changed();
            });
            var claims = plugin.claims();
            button(Icon.of(Material.GREEN_BANNER), "<#7bed9f>⚑ Territoire & crédits", List.of(
                    "<gray>Chunks : <white>" + claims.size(faction.id()) + "</white> <dark_gray>• <gray>Crédits : <white>" + claims.credits(faction.id()),
                    "<gray>Demandes en attente : <white>" + claims.requestsOf(faction.id()).size(), "",
                    "<gray>Donner des crédits, claim gratuit,", "<gray>retirer des chunks...", "", "<yellow>▸ Clic pour gérer"),
                    () -> new ClaimsAdminMenu.FactionClaims(plugin, viewer, faction, this).open());
        }

        // ── Apparition ──
        List<String> spawnTip = List.of("<gray>Où apparaissent les nouveaux membres", "<gray>à leur arrivée et après une mort",
                "<gray>(sans lit ni ancre de réapparition).", "",
                "<gray>Actuel : " + (faction.spawnLabel() == null ? "<dark_gray>spawn du monde" : "<white>" + faction.spawnLabel()));
        button(Icon.of(Material.RESPAWN_ANCHOR), "<" + ApplicationManager.BLUE + ">Apparition : ici", spawnTip, () -> {
            faction.spawn(viewer.getLocation());
            changed();
            done("Point d'apparition de " + faction.tag() + " <green>placé ici.");
        });
        if (faction.spawnLabel() != null) {
            button(Icon.of(Material.ENDER_PEARL), "<white>M'y téléporter", () -> {
                Location l = faction.spawn();
                if (l == null) {
                    fail("Le monde de ce point d'apparition n'est pas chargé.");
                    return;
                }
                close();
                viewer.teleportAsync(l);
            });
            button(Icon.item("barrier"), "<gold>Retirer l'apparition", List.of("<gray>Les nouveaux membres apparaîtront", "<gray>au spawn du monde."), () -> {
                faction.spawn(null);
                changed();
                done("Point d'apparition retiré.");
            });
        }
        button(Icon.of(Material.PLAYER_HEAD), "<white>Membres <gray>(" + members.size() + ")", List.of("<gray>Voir les membres, en retirer un.", "", "<yellow>▸ Clic pour ouvrir"),
                () -> new MembersScreen(0).open());
        button(Icon.of(Material.EMERALD), "<green>➕ Ajouter un joueur", List.of("<gray>Met un joueur directement dans", faction.tag() + "<gray>, sans candidature.",
                "<dark_gray>(Il change de faction s'il en avait une.)", "", "<yellow>▸ Clic pour choisir"), () -> new AddScreen().open());
        if (!faction.isWilderness()) {
            button(Icon.of(Material.LAVA_BUCKET), "<red>Supprimer la faction", () -> confirm("Supprimer " + Text.escape(faction.name()) + " ?",
                    List.of(members.size() > 1 ? "<gray>Les " + members.size() + " membres n'auront plus de faction" : "<gray>Le membre n'aura plus de faction", members.size() > 1 ? "<gray>(ils restent acceptés)." : "<gray>(il reste accepté).",
                            "<gray>Son territoire est libéré."), "<red>Supprimer", () -> {
                        apps.deleteFaction(faction);
                        new FactionsMenu(plugin, viewer).done("Faction <white>" + Text.escape(faction.name()) + "</white> supprimée.");
                    }));
        }
    }

    /** Met un joueur dans la faction (compté comme candidature acceptée). */
    private void add(UUID uuid, String name) {
        plugin.applications().assign(uuid, name, faction, viewer.getName());
        changed();
    }

    private boolean isMember(UUID uuid) {
        Application a = plugin.applications().application(uuid);
        return a != null && a.status() == Application.Status.ACCEPTED && faction.id().equals(a.faction());
    }

    /** Les membres, avec retrait. */
    private final class MembersScreen extends Screen {
        private static final int PER_PAGE = 16;
        private final int page;

        MembersScreen(int page) {
            super(FactionMenu.this.plugin, FactionMenu.this.viewer);
            this.page = page;
        }

        @Override
        protected String title() {
            return "<" + faction.color() + "><bold>Membres de " + Text.escape(faction.name());
        }

        @Override
        protected Screen back() {
            return new FactionMenu(plugin, viewer, faction);
        }

        @Override
        protected void build() {
            ApplicationManager apps = plugin.applications();
            List<Application> members = new ArrayList<>(apps.members(faction));
            members.sort(Comparator.comparing(a -> a.name().toLowerCase(Locale.ROOT)));
            text(members.isEmpty() ? "<gray>Aucun membre pour l'instant." : "<gray>Clic sur un membre pour le retirer de " + faction.tag() + "<gray>.");
            for (Application m : slice(members, page, PER_PAGE)) {
                boolean online = Bukkit.getPlayer(m.uuid()) != null;
                button(Icon.head(m.uuid()), (online ? "<green>● " : "<dark_gray>● ") + "<white>" + Text.escape(m.name()),
                        List.of(online ? "<green>En ligne" : "<gray>Hors ligne", "", "<red>▸ Clic pour le retirer"),
                        () -> confirm("Retirer " + Text.escape(m.name()) + " ?", List.of("<gray>Il n'aura plus de faction", "<gray>(il reste accepté sur le serveur)."),
                                "<red>Retirer", () -> {
                                    apps.setFaction(m, null);
                                    changed();
                                    new MembersScreen(page).done(Text.escape(m.name()) + " <green>retiré de la faction.");
                                }));
            }
            pager(page, pages(members.size(), PER_PAGE), p -> new MembersScreen(p).open());
            button(Icon.of(Material.BOOK), "<gray>Candidatures acceptées", () -> new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.ACCEPTED, 0).open());
        }
    }

    /** Choisir un joueur à ajouter : connectés, ou par pseudo. */
    private final class AddScreen extends Screen {
        AddScreen() {
            super(FactionMenu.this.plugin, FactionMenu.this.viewer);
        }

        @Override
        protected String title() {
            return "<green><bold>Ajouter à " + Text.escape(faction.name());
        }

        @Override
        protected Screen back() {
            return new FactionMenu(plugin, viewer, faction);
        }

        @Override
        protected void build() {
            ApplicationManager apps = plugin.applications();
            List<Player> online = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!isMember(p.getUniqueId())) {
                    online.add(p);
                }
            }
            online.sort(Comparator.comparing(p -> p.getName().toLowerCase(Locale.ROOT)));
            text(online.isEmpty() ? "<gray>Aucun joueur connecté à ajouter." : "<gray>Joueurs connectés hors de " + faction.tag() + "<gray> :");
            for (Player p : online.subList(0, Math.min(18, online.size()))) {
                Faction current = apps.factionOf(p.getUniqueId());
                button(Icon.head(p.getUniqueId()), "<white>" + Text.escape(p.getName()),
                        List.of("<gray>Faction actuelle : " + (current == null ? "<dark_gray>aucune" : current.tag()), "", "<green>▸ Clic pour l'ajouter"),
                        () -> {
                            add(p.getUniqueId(), p.getName());
                            new FactionMenu(plugin, viewer, faction).done(Text.escape(p.getName()) + " <green>ajouté à " + faction.tag() + "<green>.");
                        });
            }
            button(Icon.of(Material.NAME_TAG), "<white>Par pseudo...", List.of("<gray>Pour un joueur hors ligne", "<gray>(déjà venu sur le serveur)."),
                    () -> askText("Ajouter un joueur", List.of("<gray>Pseudo du joueur à mettre dans " + faction.tag() + "<gray> :"), "", 16, 1, input -> {
                        String name = input.strip();
                        if (name.isEmpty()) {
                            return "Écris un pseudo.";
                        }
                        UUID uuid = null;
                        String real = null;
                        Player p = Bukkit.getPlayerExact(name);
                        if (p != null) {
                            uuid = p.getUniqueId();
                            real = p.getName();
                        } else {
                            OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(name);
                            if (off != null && off.getName() != null) {
                                uuid = off.getUniqueId();
                                real = off.getName();
                            } else {
                                Application known = apps.find(name);
                                if (known != null) {
                                    uuid = known.uuid();
                                    real = known.name();
                                }
                            }
                        }
                        if (uuid == null) {
                            return "Joueur inconnu : il doit s'être déjà connecté au serveur.";
                        }
                        if (isMember(uuid)) {
                            return real + " est déjà dans cette faction.";
                        }
                        add(uuid, real);
                        new FactionMenu(plugin, viewer, faction).done(Text.escape(real) + " <green>ajouté à " + faction.tag() + "<green>.");
                        return null;
                    }));
        }
    }

    private final class ColorScreen extends Screen {
        ColorScreen() {
            super(FactionMenu.this.plugin, FactionMenu.this.viewer);
        }

        @Override
        protected String title() {
            return "<" + faction.color() + "><bold>Couleur de " + Text.escape(faction.name());
        }

        @Override
        protected Screen back() {
            return new FactionMenu(plugin, viewer, faction);
        }

        @Override
        protected void build() {
            for (String c : Faction.COLORS) {
                boolean current = c.equals(faction.color());
                button(Icon.NONE, "<" + c + ">■■■ " + Text.escape(faction.name()) + (current ? " <white>◀" : ""), () -> {
                    faction.color(c);
                    changed();
                    new FactionMenu(plugin, viewer, faction).open();
                });
            }
        }
    }
}
