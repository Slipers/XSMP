package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.MobCaps;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Réglage du nombre de mobs passifs et agressifs, en % du normal.
 */
public final class MobsMenu extends Menu {

    public MobsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 3;
    }

    @Override
    protected String title() {
        return "<gradient:#7bd88f:#ff5e62><bold>Mobs</bold></gradient> <dark_gray>• Apparitions";
    }

    @Override
    protected void build() {
        set(4, Items.item(Material.BOOK, "<gold><bold>Apparition des mobs",
                "<gray>Règle combien de mobs apparaissent", "<gray>naturellement, en % du normal (vanilla = 100 %).",
                "", "<gray>Pas assez de vaches ? Monte les passifs.", "<gray>Trop de monstres la nuit ? Baisse les agressifs.",
                "", "<dark_gray>Effet immédiat, dans tous les mondes.", "<dark_gray>Les spawners ne sont pas touchés.",
                "<dark_gray>En commande : /xsmp mobs \\<passifs|agressifs> \\<%>"));

        set(11, kindItem(MobCaps.Kind.PASSIVE, Material.COW_SPAWN_EGG, "<green>"), click -> adjust(MobCaps.Kind.PASSIVE, click));
        set(15, kindItem(MobCaps.Kind.HOSTILE, Material.ZOMBIE_HEAD, "<red>"), click -> adjust(MobCaps.Kind.HOSTILE, click));

        set(18, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.WORLD)));
        set(22, Items.item(Material.WATER_BUCKET, "<white><bold>Tout remettre à la normale", "<gray>Passifs et agressifs à 100 %.", "", "<yellow>▸ Clic"),
                click -> {
                    plugin.mobs().setPercent(MobCaps.Kind.PASSIVE, 100);
                    plugin.mobs().setPercent(MobCaps.Kind.HOSTILE, 100);
                    Text.send(viewer, "<prefix><gray>Apparition des mobs remise à la normale <dark_gray>(100 %)</dark_gray>.");
                    playSuccess();
                    refresh();
                });
        set(26, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }

    private ItemStack kindItem(MobCaps.Kind kind, Material icon, String color) {
        MobCaps mobs = plugin.mobs();
        int percent = mobs.percent(kind);
        List<String> lore = new ArrayList<>();
        lore.add("<gray>" + capitalize(kind.examples()));
        lore.add("");
        lore.add("<gray>Réglage : " + MobCaps.coloredPercent(percent));
        lore.add("<gray>Limite de spawn : <white>" + mobs.limit(kind) + "</white> <dark_gray>(normal : " + mobs.normalLimit(kind) + ")");
        lore.add("<gray>Chargés en ce moment : <white>" + mobs.loaded(kind));
        lore.add("");
        if (percent == 0) {
            lore.add("<red>0 % : plus aucune apparition naturelle.");
        } else if (percent > 200) {
            lore.add("<gold>⚠ Beaucoup de mobs : risque de lag.");
        }
        if (kind == MobCaps.Kind.PASSIVE) {
            lore.add("<dark_gray>Baisser n'enlève pas les animaux déjà là,");
            lore.add("<dark_gray>ça empêche juste d'en faire apparaître d'autres.");
        } else {
            lore.add("<dark_gray>Les monstres en trop disparaissent d'eux-mêmes.");
        }
        lore.add("");
        lore.add("<yellow>▸ Clic gauche : +10 %");
        lore.add("<yellow>▸ Clic droit : −10 %");
        lore.add("<yellow>▸ Shift + clic : ±50 %");
        lore.add("<yellow>▸ Touche Q : remettre à 100 %");
        ItemStack item = Items.item(icon, color + "<bold>" + kind.label() + " : <white>" + percent + " %", lore);
        return percent == 100 ? item : Items.glow(item);
    }

    private void adjust(MobCaps.Kind kind, ClickType click) {
        int current = plugin.mobs().percent(kind);
        int next;
        if (click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
            next = 100;
        } else {
            int step = click.isShiftClick() ? 50 : 10;
            next = current + (click.isRightClick() ? -step : step);
        }
        int value = plugin.mobs().setPercent(kind, next);
        if (value == current) {
            playError();
            return;
        }
        Text.send(viewer, "<prefix><gray>" + kind.label() + " : " + MobCaps.coloredPercent(value) + "<gray>.");
        refresh();
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
