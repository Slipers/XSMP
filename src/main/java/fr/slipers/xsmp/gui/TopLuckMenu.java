package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.TopLuck;
import fr.slipers.xsmp.feature.TopLuck.Ore;
import fr.slipers.xsmp.feature.TopLuck.Stats;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /xsmp topluck (menu vanilla) : les joueurs classés par « chance » aux minerais rares (anti x-ray).
 */
public final class TopLuckMenu extends Screen {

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

    private static final int PER_PAGE = 20;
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
    protected String title() {
        return "<#ff7a59><bold>TopLuck</bold> <dark_gray>• <gray>minerais rares";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.PLAYERS);
    }

    @Override
    protected void build() {
        TopLuck luck = plugin.topLuck();
        List<Stats> everyone = luck.all();
        List<Stats> rows = new ArrayList<>(onlineOnly ? everyone.stream().filter(Stats::online).toList() : everyone);
        rows.sort(comparator(luck));
        int pages = pages(rows.size(), PER_PAGE);
        int current = Math.min(page, pages - 1);
        text("<gray>Pour chaque filon rare, XSMP regarde s'il était <white>visible</white> (grotte,",
                "<gray>eau, lave...) ou <#ff7a59>caché</#ff7a59> (creusé droit dessus sans le voir).",
                "<gray>Seuls les filons cachés font monter le score. Survole un joueur.",
                "<dark_gray>Trié par : " + sort.label + " • " + rows.size() + " joueur(s)" + (pages > 1 ? " • page " + (current + 1) + "/" + pages : ""));
        if (rows.isEmpty()) {
            text("<dark_gray>Personne pour l'instant.");
        }
        int rank = current * PER_PAGE;
        for (Stats s : slice(rows, current, PER_PAGE)) {
            rank++;
            double score = luck.score(s);
            boolean judged = luck.judged(s);
            String color = judged ? TopLuck.scoreColor(score) : "#bdbdc6";
            List<String> tip = new ArrayList<>();
            tip.add("<gray>#" + rank + " <" + color + "><bold>" + Text.escape(s.name()));
            tip.addAll(lore(luck, s));
            tip.add("");
            tip.add("<yellow>▸ Clic : téléportation, inventaire, détail...");
            String label = "<gray>#" + rank + " <" + color + ">" + Text.escape(s.name()) + (judged ? " <gray>" + Math.round(score) : "");
            button(Icon.head(s.uuid()), label, tip, () -> new PlayerScreen(s.uuid(), s.name()).open());
        }
        pager(current, pages, p -> new TopLuckMenu(plugin, viewer, p, sort, onlineOnly).open());
        List<String> sortTip = new ArrayList<>();
        for (Sort o : Sort.values()) {
            sortTip.add((o == sort ? "<gold>▶ " : "<dark_gray>  ") + o.label);
        }
        sortTip.add("");
        sortTip.add("<yellow>▸ Clic pour changer");
        button(Icon.of(Material.HOPPER), "<gold>Tri : <white>" + sort.label, sortTip,
                () -> new TopLuckMenu(plugin, viewer, 0, sort.next(), onlineOnly).open());
        button(Icon.of(onlineOnly ? Material.LIME_DYE : Material.GRAY_DYE), "<aqua>Joueurs : <white>" + (onlineOnly ? "en ligne" : "tous"),
                List.of("<gray>Afficher " + (onlineOnly ? "aussi les joueurs hors ligne" : "seulement les joueurs en ligne")),
                () -> new TopLuckMenu(plugin, viewer, 0, sort, !onlineOnly).open());
        List<String> info = new ArrayList<>();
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
        button(Icon.of(Material.SPYGLASS), "<gray>Comment ça marche", info, this::refresh);
        toggle(Icon.of(Material.BELL), "<white>Alertes", luck.alertsEnabled(), List.of(
                "<gray>Préviens les admins (et Discord) quand", "<gray>un joueur creuse droit vers trop de", "<gray>minerais cachés."),
                value -> saveConfig("topluck.alerts", value));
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

    /** Le détail d'un joueur (survol et bouton « détail »). */
    private List<String> lore(TopLuck luck, Stats s) {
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
        return lore;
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

    // ───────────────────────────── Un joueur ─────────────────────────────

    private final class PlayerScreen extends Screen {
        private final UUID uuid;
        private final String name;

        PlayerScreen(UUID uuid, String name) {
            super(TopLuckMenu.this.plugin, TopLuckMenu.this.viewer);
            this.uuid = uuid;
            this.name = name;
        }

        @Override
        protected String title() {
            return "<#ff7a59><bold>TopLuck</bold> <dark_gray>• <white>" + Text.escape(name);
        }

        @Override
        protected Screen back() {
            return new TopLuckMenu(plugin, viewer, page, sort, onlineOnly);
        }

        @Override
        protected void build() {
            TopLuck luck = plugin.topLuck();
            Stats s = luck.all().stream().filter(x -> x.uuid().equals(uuid)).findFirst().orElse(null);
            if (s == null) {
                text("<red>Plus de données pour ce joueur.");
                return;
            }
            double score = luck.score(s);
            text("<gray>Score de chance : " + (luck.judged(s) ? "<" + TopLuck.scoreColor(score) + "><bold>" + Math.round(score) + "/100</bold> " : "")
                    + luck.verdict(s));
            Player target = Bukkit.getPlayer(uuid);
            if (target == null) {
                text("<dark_gray>Hors ligne : téléportation et inventaire indisponibles.");
            } else {
                button(Icon.of(Material.ENDER_PEARL), "<white>Se téléporter", () -> {
                    close();
                    viewer.teleport(target);
                });
                button(Icon.of(Material.CHEST), "<white>Son inventaire", () -> {
                    detach();
                    plugin.inventories().open(viewer, target, fr.slipers.xsmp.inventory.InventoryBackups.Kind.INVENTORY);
                });
                button(Icon.of(Material.ENDER_CHEST), "<white>Son coffre de l'Ender", () -> {
                    detach();
                    plugin.inventories().open(viewer, target, fr.slipers.xsmp.inventory.InventoryBackups.Kind.ENDER);
                });
            }
            button(Icon.of(Material.WRITABLE_BOOK), "<white>Détail dans le chat", lore(luck, s), () -> {
                close();
                Bukkit.dispatchCommand(viewer, "xsmp topluck " + name);
            });
        }
    }
}
