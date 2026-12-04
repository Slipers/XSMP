package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.TopLuck;
import fr.slipers.xsmp.feature.TopLuck.Ore;
import fr.slipers.xsmp.feature.TopLuck.Stats;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * /xsmp topluck : les joueurs classés par "chance" aux minerais rares (anti x-ray).
 */
public final class TopLuckMenu extends Menu {

    public enum Sort {
        SCORE("Score de chance"),
        HIDDEN("Filons cachés"),
        DIAMOND("Diamants (%)"),
        DEBRIS("Débris antiques (%)"),
        MINED("Blocs minés");

        private final String label;

        Sort(String label) {
            this.label = label;
        }

        Sort next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    private static final int PER_PAGE = 45;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.systemDefault());

    private final int page;
    private final Sort sort;
    private final boolean onlineOnly;

    public TopLuckMenu(XSMPPlugin plugin, Player viewer) {
        this(plugin, viewer, 0, Sort.SCORE, false);
    }

    public TopLuckMenu(XSMPPlugin plugin, Player viewer, int page, Sort sort, boolean onlineOnly) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
        this.sort = sort;
        this.onlineOnly = onlineOnly;
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<dark_gray>TopLuck · minerais rares";
    }

    @Override
    protected void build() {
        TopLuck luck = plugin.topLuck();
        List<Stats> everyone = luck.all();
        List<Stats> rows = new ArrayList<>(onlineOnly ? everyone.stream().filter(Stats::online).toList() : everyone);
        rows.sort(comparator(luck));

        int pages = Math.max(1, (rows.size() + PER_PAGE - 1) / PER_PAGE);
        int current = Math.min(page, pages - 1);
        for (int slot = 0; slot < PER_PAGE; slot++) {
            clear(slot);
            int idx = current * PER_PAGE + slot;
            if (idx >= rows.size()) {
                continue;
            }
            Stats s = rows.get(idx);
            set(slot, head(luck, s, idx + 1), click -> onClick(s, click));
        }

        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.PLAYERS)));
        if (current > 0) {
            set(47, Items.item(Material.SPECTRAL_ARROW, "<yellow>◀ Page précédente"),
                    click -> navigate(new TopLuckMenu(plugin, viewer, current - 1, sort, onlineOnly)));
        }
        List<String> sortLore = new ArrayList<>();
        for (Sort s : Sort.values()) {
            sortLore.add((s == sort ? "<gold>▶ " : "<dark_gray>  ") + s.label);
        }
        sortLore.add("");
        sortLore.add("<yellow>▸ Clic pour changer");
        set(48, Items.item(Material.HOPPER, "<gold><bold>Trier par : <white>" + sort.label, sortLore),
                click -> navigate(new TopLuckMenu(plugin, viewer, 0, sort.next(), onlineOnly)));

        List<String> info = new ArrayList<>();
        info.add("<gray>Pour chaque filon de minerai rare, XSMP");
        info.add("<gray>regarde s'il était <white>visible</white> (grotte, eau,");
        info.add("<gray>lave...) ou <#ff7a59>caché</#ff7a59> : le joueur a creusé");
        info.add("<gray>lui-même jusqu'à lui sans pouvoir le voir.");
        info.add("<gray>Miner dans les grottes ne fait <white>pas</white> monter");
        info.add("<gray>le score : seuls les filons cachés comptent.");
        info.add("");
        info.add("<white>Suspect à partir de <dark_gray>(filons cachés / 1000 blocs)");
        for (Ore ore : Ore.values()) {
            if (ore.rare()) {
                info.add("<" + ore.color() + ">" + ore.label() + " <dark_gray>→ <white>" + Math.round(luck.hiddenThreshold(ore)));
            }
        }
        info.add("<dark_gray>Un mineur normal : ~1 filon / 1000 blocs.");
        info.add("");
        info.add("<gray>Les statistiques Minecraft (d'avant le");
        info.add("<gray>suivi) donnent au plus <#ffd23f>À surveiller</#ffd23f>.");
        info.add("");
        info.add("<gray>Page <white>" + (current + 1) + "/" + pages + "</white> · <white>" + rows.size() + "</white> joueur(s)");
        set(49, Items.item(Material.SPYGLASS, "<#ff7a59><bold>TopLuck", info));

        set(50, Items.item(onlineOnly ? Material.LIME_DYE : Material.GRAY_DYE,
                        "<aqua><bold>Joueurs : <white>" + (onlineOnly ? "en ligne" : "tous"),
                        "<gray>Afficher " + (onlineOnly ? "aussi les joueurs hors ligne" : "seulement les joueurs en ligne"), "",
                        "<yellow>▸ Clic pour changer"),
                click -> navigate(new TopLuckMenu(plugin, viewer, 0, sort, !onlineOnly)));
        if (current < pages - 1) {
            set(51, Items.item(Material.SPECTRAL_ARROW, "<yellow>Page suivante ▶"),
                    click -> navigate(new TopLuckMenu(plugin, viewer, current + 1, sort, onlineOnly)));
        }
        boolean alerts = luck.alertsEnabled();
        set(53, Items.item(alerts ? Material.BELL : Material.GRAY_DYE, (alerts ? "<green>" : "<red>") + "<bold>Alertes : " + (alerts ? "activées" : "désactivées"),
                "<gray>Préviens les admins (et Discord) quand", "<gray>un joueur creuse droit vers trop de", "<gray>minerais cachés.", "",
                "<yellow>▸ Clic pour " + (alerts ? "désactiver" : "activer")), click -> {
            plugin.getConfig().set("topluck.alerts", !alerts);
            plugin.saveConfig();
            refresh();
        });
    }

    private Comparator<Stats> comparator(TopLuck luck) {
        Comparator<Stats> byName = Comparator.comparing(s -> s.name().toLowerCase(Locale.ROOT));
        return switch (sort) {
            case SCORE -> Comparator.comparingDouble((Stats s) -> luck.score(s)).reversed()
                    .thenComparing(Comparator.comparingInt((Stats s) -> luck.hiddenVeins(s.uuid())).reversed()).thenComparing(byName);
            case HIDDEN -> Comparator.comparingInt((Stats s) -> luck.hiddenVeins(s.uuid())).reversed()
                    .thenComparing(Comparator.comparingDouble((Stats s) -> luck.score(s)).reversed()).thenComparing(byName);
            case DIAMOND -> Comparator.comparingDouble((Stats s) -> s.base(Ore.DIAMOND) >= luck.minBlocks() ? s.percent(Ore.DIAMOND) : -1).reversed().thenComparing(byName);
            case DEBRIS -> Comparator.comparingDouble((Stats s) -> s.base(Ore.DEBRIS) >= luck.minBlocks() ? s.percent(Ore.DEBRIS) : -1).reversed().thenComparing(byName);
            case MINED -> Comparator.comparingInt(Stats::total).reversed().thenComparing(byName);
        };
    }

    private org.bukkit.inventory.ItemStack head(TopLuck luck, Stats s, int rank) {
        double score = luck.score(s);
        boolean judged = luck.judged(s);
        List<String> lore = new ArrayList<>();
        lore.add(s.online() ? "<green>● En ligne" : "<gray>● Hors ligne");
        lore.add("<gray>Score de chance : " + (judged ? "<" + TopLuck.scoreColor(score) + "><bold>" + Math.round(score) + "/100</bold> " : "")
                + luck.verdict(s));
        String reason = score >= 25 ? luck.reason(s) : null;
        if (reason != null) {
            lore.add("<dark_gray>» <gray>" + Text.escape(reason));
        }

        lore.add("");
        TopLuck.Tracking t = luck.tracking(s.uuid());
        if (t == null) {
            lore.add("<white>Suivi en direct : <dark_gray>rien miné depuis l'installation");
        } else {
            lore.add("<white>Suivi en direct <dark_gray>(depuis le " + DATE.format(Instant.ofEpochMilli(t.since())) + ")");
            lore.add("<dark_gray>  Blocs minés : <white>" + t.total().overworld() + "</white> · Nether : <white>" + t.total().nether());
            for (Ore ore : Ore.values()) {
                if (ore.rare()) {
                    lore.add(tracked(luck, s, ore, t.total()));
                }
            }
        }

        lore.add("");
        lore.add("<white>Statistiques Minecraft <dark_gray>(tout l'historique)");
        lore.add("<dark_gray>  Monde normal : <white>" + s.overworld() + "</white> blocs · <white>" + s.overworldOres() + "</white> minerais");
        for (Ore ore : Ore.values()) {
            if (!ore.nether()) {
                lore.add(line(luck, s, ore));
            }
        }
        lore.add("<dark_gray>  Nether : <white>" + s.nether() + "</white> blocs");
        lore.add(line(luck, s, Ore.DEBRIS));
        List<TopLuck.Find> finds = luck.finds(s.uuid());
        if (!finds.isEmpty()) {
            lore.add("");
            lore.add("<gray>Derniers filons :");
            for (TopLuck.Find f : finds.subList(0, Math.min(3, finds.size()))) {
                lore.add("<dark_gray>• <" + f.ore().color() + ">" + f.count() + "× " + f.ore().single() + "</" + f.ore().color() + ">" + f.exposureTag()
                        + " <gray>" + f.x() + " " + f.y() + " " + f.z() + " <dark_gray>(" + TopLuck.ago(f.time()) + ")");
            }
        }
        lore.add("");
        if (s.online()) {
            lore.add("<yellow>▸ Clic gauche : se téléporter à lui");
            lore.add("<yellow>▸ Clic droit : voir son inventaire");
            lore.add("<yellow>▸ Maj + clic : voir son coffre de l'Ender");
        }
        lore.add("<yellow>▸ Touche Q : détail dans le chat");
        String color = judged ? TopLuck.scoreColor(score) : "#bdbdc6";
        return Items.head(s.uuid(), s.name(), "<gray>#" + rank + " <" + color + "><bold>" + s.name(), lore);
    }

    /** "  Diamants : 3 cachés · 12 visibles" (⚠ si suspect). */
    static String tracked(TopLuck luck, Stats s, Ore ore, TopLuck.Counts c) {
        boolean hot = luck.trackedScore(s.uuid(), ore) >= 50;
        int hidden = c.hidden(ore);
        int visible = c.visible(ore);
        return "<" + ore.color() + ">  " + ore.label() + " : " + (hot ? "<#ff7a59><bold>" : "<white>") + hidden + " caché" + (hidden > 1 ? "s" : "")
                + (hot ? "</bold> ⚠</#ff7a59>" : "</white>") + " <dark_gray>· <gray>" + visible + " visible" + (visible > 1 ? "s" : "");
    }

    /** "  Diamants : 77 (8,76 % des blocs, 35 % des minerais)" (⚠ si l'historique est louche). */
    static String line(TopLuck luck, Stats s, Ore ore) {
        String detail = "";
        if (s.base(ore) > 0 && s.count(ore) > 0) {
            detail = " <dark_gray>(" + TopLuck.percent(s.percent(ore)) + " des blocs"
                    + (ore.rare() && !ore.nether() && s.overworldOres() > 0 ? ", " + TopLuck.percent(s.share(ore)) + " des minerais" : "") + ")";
        }
        boolean hot = ore.rare() && luck.historyScore(s, ore) >= 25;
        return "<" + ore.color() + ">  " + ore.label() + " : " + (hot ? "<#ffd23f><bold>" : "<white>") + s.count(ore)
                + (hot ? "</bold> ⚠</#ffd23f>" : "</white>") + detail;
    }

    private void onClick(Stats s, ClickType click) {
        Player target = Bukkit.getPlayer(s.uuid());
        if (click == ClickType.DROP || click == ClickType.CONTROL_DROP || target == null) {
            closeLater();
            Bukkit.getScheduler().runTask(plugin, () -> Bukkit.dispatchCommand(viewer, "xsmp topluck " + s.name()));
            return;
        }
        if (click.isShiftClick()) {
            Bukkit.getScheduler().runTask(plugin, () -> viewer.openInventory(target.getEnderChest()));
        } else if (click.isRightClick()) {
            Bukkit.getScheduler().runTask(plugin, () -> viewer.openInventory(target.getInventory()));
        } else {
            closeLater();
            Bukkit.getScheduler().runTask(plugin, () -> viewer.teleport(target));
        }
    }
}
