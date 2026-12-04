package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Réglages d'une faction : nom, couleur, tag, chat, point d'apparition, membres.
 */
public final class FactionMenu extends Menu {

    private final Faction faction;
    private boolean confirmDelete;

    public FactionMenu(XSMPPlugin plugin, Player viewer, Faction faction) {
        super(plugin, viewer);
        this.faction = faction;
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return "<" + faction.color() + "><bold>⚑ " + Text.escape(faction.name()) + "</bold></" + faction.color() + "> <dark_gray>• Faction";
    }

    @Override
    protected Menu copy() {
        return new FactionMenu(plugin, viewer, faction);
    }

    private void changed() {
        plugin.applications().factionChanged();
        refresh();
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();
        List<Application> members = apps.members(faction);

        set(4, Items.glow(Items.item(faction.banner(), "<" + faction.color() + "><bold>" + Text.escape(faction.name()),
                "<gray>Aperçu dans la tab list et le chat :", "<white>" + Text.escape(viewer.getName()) + " " + faction.tag(), "",
                "<gray>Membres : <white>" + members.size())));

        // ── Nom ──
        set(19, Items.item(Material.NAME_TAG, "<white><bold>Nom", "<gray>Actuel : <" + faction.color() + ">" + Text.escape(faction.name()), "", "<yellow>▸ Clic pour renommer"),
                click -> ask("<white>Nouveau nom de la faction ? <gray>(24 caractères max)", input -> {
                    String name = input.trim();
                    if (name.isEmpty() || name.length() > 24) {
                        Text.send(viewer, "<prefix><red>Nom invalide (1 à 24 caractères).");
                        return;
                    }
                    faction.name(name);
                    plugin.applications().factionChanged();
                    Text.send(viewer, "<prefix><green>Faction renommée en " + faction.tag() + "<green>.");
                }));

        // ── Couleur ──
        List<String> colorLore = new ArrayList<>();
        colorLore.add("<gray>Couleur du tag et du nom.");
        colorLore.add("");
        StringBuilder palette = new StringBuilder();
        for (String c : Faction.COLORS) {
            palette.append("<").append(c).append(">").append(c.equals(faction.color()) ? "■" : "□").append("</").append(c).append("> ");
        }
        colorLore.add(palette.toString().trim());
        colorLore.add("");
        colorLore.add("<yellow>▸ Clic gauche : couleur suivante");
        colorLore.add("<yellow>▸ Clic droit : couleur précédente");
        set(20, Items.item(faction.wool(), "<" + faction.color() + "><bold>Couleur", colorLore), click -> {
            faction.nextColor(click.isRightClick());
            plugin.applications().factionChanged();
            // Rouvert (et pas seulement redessiné) pour que le titre prenne la nouvelle couleur
            navigate(new FactionMenu(plugin, viewer, faction));
        });

        // ── Tag ──
        boolean tag = faction.tagVisible();
        var tagItem = Items.item(tag ? Material.OAK_HANGING_SIGN : Material.SPYGLASS,
                tag ? "<green><bold>Tag visible par tous" : "<gold><bold>Étiquette admin seule",
                tag ? List.of("<gray>Le tag " + faction.tag() + " <gray>est affiché après", "<gray>le pseudo (tab list, au-dessus de la tête, chat).", "",
                        "<yellow>▸ Clic : le cacher aux joueurs")
                        : List.of("<gray>Personne ne voit la faction en jeu :", "<gray>elle n'apparaît que dans ce menu", "<gray>et dans les candidatures.", "",
                        "<yellow>▸ Clic : afficher le tag"));
        set(21, tag ? Items.glow(tagItem) : tagItem, click -> {
            faction.tagVisible(!tag);
            changed();
        });

        // ── Chat ──
        boolean chat = faction.chat();
        String prefix = Text.escape(apps.factionChatPrefix());
        var chatItem = Items.item(chat ? Material.WRITABLE_BOOK : Material.GRAY_DYE, (chat ? "<green>" : "<red>") + "<bold>Chat de faction",
                List.of("<gray>Un message qui commence par <white>" + prefix + "</white>", "<gray>n'est lu que par les membres", "<gray>(et les admins).", "",
                        chat ? "<green><bold>✔ ACTIVÉ" : "<red><bold>✖ DÉSACTIVÉ", "<yellow>▸ Clic pour " + (chat ? "désactiver" : "activer")));
        set(22, chat ? Items.glow(chatItem) : chatItem, click -> {
            faction.chat(!chat);
            changed();
        });

        // ── Apparition ──
        List<String> spawnLore = new ArrayList<>();
        spawnLore.add("<gray>Où apparaissent les nouveaux membres");
        spawnLore.add("<gray>à leur arrivée et après une mort");
        spawnLore.add("<gray>(sans lit ni ancre de réapparition).");
        spawnLore.add("");
        spawnLore.add("<gray>Actuel : " + (faction.spawnLabel() == null ? "<dark_gray>spawn du monde" : "<white>" + faction.spawnLabel()));
        spawnLore.add("");
        spawnLore.add("<yellow>▸ Clic gauche : ici (ma position)");
        if (faction.spawnLabel() != null) {
            spawnLore.add("<yellow>▸ Clic droit : m'y téléporter");
            spawnLore.add("<yellow>▸ Maj + clic : retirer");
        }
        set(23, Items.item(Material.RESPAWN_ANCHOR, "<" + ApplicationManager.BLUE + "><bold>Point d'apparition", spawnLore), click -> {
            if (click.isShiftClick()) {
                faction.spawn(null);
                changed();
            } else if (click.isRightClick()) {
                Location l = faction.spawn();
                if (l != null) {
                    closeLater();
                    viewer.teleportAsync(l);
                } else {
                    playError();
                }
            } else {
                faction.spawn(viewer.getLocation());
                Text.send(viewer, "<prefix><green>Point d'apparition de " + faction.tag() + " <green>placé ici.");
                changed();
            }
        });

        // ── Membres ──
        List<String> memberLore = new ArrayList<>();
        if (members.isEmpty()) {
            memberLore.add("<dark_gray>Aucun membre pour l'instant.");
        }
        for (Application m : members.subList(0, Math.min(15, members.size()))) {
            memberLore.add("<dark_gray>  • <white>" + Text.escape(m.name()));
        }
        if (members.size() > 15) {
            memberLore.add("<dark_gray>  ... et " + (members.size() - 15) + " autre(s)");
        }
        memberLore.add("");
        memberLore.add("<dark_gray>Change la faction d'un joueur depuis");
        memberLore.add("<dark_gray>sa candidature (onglet Acceptées).");
        set(24, Items.amount(Items.item(Material.PLAYER_HEAD, "<white><bold>Membres (" + members.size() + ")", memberLore), Math.max(1, members.size())),
                click -> navigate(new ApplicationsMenu(plugin, viewer, ApplicationsMenu.Filter.ACCEPTED, 0)));

        // ── Suppression ──
        if (confirmDelete) {
            set(25, Items.glow(Items.item(Material.TNT, "<red><bold>Confirmer la suppression ?",
                            "<gray>Les " + members.size() + " membre(s) n'auront plus de faction", "<gray>(ils restent acceptés).", "", "<red>▸ Clic pour supprimer")),
                    click -> {
                        apps.deleteFaction(faction);
                        Text.send(viewer, "<prefix><gray>Faction <white>" + Text.escape(faction.name()) + "</white> supprimée.");
                        navigate(new FactionsMenu(plugin, viewer));
                    });
        } else {
            set(25, Items.item(Material.LAVA_BUCKET, "<red><bold>Supprimer la faction", "", "<yellow>▸ Clic"), click -> {
                confirmDelete = true;
                refresh();
            });
        }

        set(36, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new FactionsMenu(plugin, viewer)));
        set(44, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }
}
