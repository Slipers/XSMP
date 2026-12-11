package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.MobCaps;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Apparition des mobs (menu vanilla) : nombre de mobs passifs et agressifs, en % du normal. */
public final class MobsMenu extends Screen {

    public MobsMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<gradient:#7bd88f:#ff5e62><bold>Apparition des mobs</bold></gradient>";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.WORLD);
    }

    @Override
    protected void build() {
        text("<gray>Combien de mobs apparaissent naturellement, en % du normal",
                "<gray>(vanilla = 100 %). Effet immédiat, dans tous les mondes.",
                "<dark_gray>Les spawners ne sont pas touchés. Commande : /xsmp mobs passifs|agressifs [pourcentage]");
        kind(MobCaps.Kind.PASSIVE, Material.COW_SPAWN_EGG, "<green>");
        kind(MobCaps.Kind.HOSTILE, Material.ZOMBIE_SPAWN_EGG, "<red>");
        MobCaps mobs = plugin.mobs();
        int xp = mobs.breedingXpPercent();
        button(Icon.of(Material.EXPERIENCE_BOTTLE), "<white>XP de l'élevage <aqua>" + xp + " %", List.of(
                "<gray>XP donnée quand deux animaux font un", "<gray>petit, en % du normal (vanilla : 1 à 7).", "",
                "<gray>Par petit : <white>" + (xp == 0 ? "aucune XP" : MobCaps.scaledXp(1, xp) + " à " + MobCaps.scaledXp(7, xp) + " points"),
                "", "<yellow>▸ Clic pour régler"),
                () -> askNumber("XP de l'élevage", List.of("<gray>XP d'une reproduction, en % du normal.", "<dark_gray>100 % = vanilla (1 à 7 points)."),
                        0, MobCaps.XP_MAX, 25, xp, " %", mobs::setBreedingXpPercent));
        button(Icon.of(Material.WATER_BUCKET), "<white>Tout à 100 %", List.of("<gray>Passifs et agressifs à la normale."), () -> {
            plugin.mobs().setPercent(MobCaps.Kind.PASSIVE, 100);
            plugin.mobs().setPercent(MobCaps.Kind.HOSTILE, 100);
            done("Apparition des mobs remise à la normale (100 %).");
        });
    }

    private void kind(MobCaps.Kind kind, Material icon, String color) {
        MobCaps mobs = plugin.mobs();
        int percent = mobs.percent(kind);
        List<String> tip = new ArrayList<>();
        tip.add("<gray>" + capitalize(kind.examples()));
        tip.add("");
        tip.add("<gray>Réglage : " + MobCaps.coloredPercent(percent));
        tip.add("<gray>Limite de spawn : <white>" + mobs.limit(kind) + "</white> <dark_gray>(normal : " + mobs.normalLimit(kind) + ")");
        tip.add("<gray>Chargés en ce moment : <white>" + mobs.loaded(kind));
        if (percent == 0) {
            tip.add("<red>0 % : plus aucune apparition naturelle.");
        } else if (percent > 200) {
            tip.add("<gold>⚠ Beaucoup de mobs : risque de lag.");
        }
        tip.add("");
        tip.add("<yellow>▸ Clic pour régler");
        button(Icon.of(icon), color + kind.label() + " <white>" + percent + " %", tip,
                () -> askNumber(kind.label(), List.of("<gray>" + capitalize(kind.examples()),
                                kind == MobCaps.Kind.PASSIVE ? "<dark_gray>Baisser n'enlève pas les animaux déjà là."
                                        : "<dark_gray>Les monstres en trop disparaissent d'eux-mêmes."),
                        MobCaps.MIN, MobCaps.MAX, 10, percent, " %", value -> plugin.mobs().setPercent(kind, value)));
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
