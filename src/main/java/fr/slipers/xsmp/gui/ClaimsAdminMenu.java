package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Claims de faction (menu admin) : demandes à valider, territoire et crédits de chaque faction, réglages. */
public final class ClaimsAdminMenu extends Screen {

    private static final String GREEN = "<#7bed9f>";
    private static final List<Material> ITEMS = List.of(Material.NETHER_STAR, Material.HEART_OF_THE_SEA, Material.NETHERITE_INGOT,
            Material.TOTEM_OF_UNDYING, Material.DRAGON_EGG, Material.BEACON);

    public ClaimsAdminMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    private ClaimManager claims() {
        return plugin.claims();
    }

    @Override
    protected String title() {
        return "<gradient:#7bed9f:#7fe7ff><bold>⚑ Claims</bold></gradient>";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS);
    }

    @Override
    protected void build() {
        ClaimManager c = claims();
        int pending = c.requests().size();
        text((c.enabled() ? "<green>● Activés" : "<red>● Désactivés") + " <dark_gray>• <white>" + c.totalChunks() + "</white> <gray>chunk(s)"
                + (pending > 0 ? " <dark_gray>• " + GREEN + "✉ " + pending + " demande(s)" : ""));
        button(Icon.of(Material.WRITABLE_BOOK), (pending > 0 ? GREEN : "<white>") + "Demandes <gray>(" + pending + ")",
                List.of("<gray>Demandes de claim à valider.", "", "<yellow>▸ Clic pour ouvrir"), () -> new RequestsScreen().open());
        for (Faction f : plugin.applications().factions()) {
            if (f.isWilderness()) {
                continue;
            }
            button(Icon.of(f.banner()), f.tag() + " <gray>" + c.size(f.id()) + " ch. • " + c.credits(f.id()) + " cr.", List.of(
                    "<gray>Chunks : <white>" + c.size(f.id()), "<gray>Crédits : <white>" + c.credits(f.id()),
                    "<gray>Fondation : " + (c.founded(f.id()) ? "<green>faite" : "<gold>pas encore"), "", "<yellow>▸ Clic pour gérer"),
                    () -> new FactionClaims(plugin, viewer, f, this).open());
        }
        button(Icon.of(Material.COMPARATOR), "<white>Réglages des claims", List.of("<gray>Coûts, limite, protections...", "", "<yellow>▸ Clic pour ouvrir"),
                () -> new SettingsScreen().open());
    }

    /** Téléporte l'admin au milieu d'un chunk (sur le bloc le plus haut). */
    static void teleport(Screen from, Player viewer, String world, int cx, int cz) {
        World w = Bukkit.getWorld(world);
        if (w == null) {
            from.fail("Le monde " + world + " n'est pas chargé.");
            return;
        }
        from.close();
        int x = cx * 16 + 8;
        int z = cz * 16 + 8;
        w.getChunkAtAsync(cx, cz).thenRun(() -> {
            Location l = w.getEnvironment() == World.Environment.NETHER
                    ? new Location(w, x + 0.5, viewer.getLocation().getY(), z + 0.5)
                    : new Location(w, x + 0.5, w.getHighestBlockYAt(x, z) + 1, z + 0.5);
            viewer.teleportAsync(l);
        });
    }

    // ───────────────────────────── Demandes ─────────────────────────────

    private final class RequestsScreen extends Screen {
        RequestsScreen() {
            super(ClaimsAdminMenu.this.plugin, ClaimsAdminMenu.this.viewer);
        }

        @Override
        protected String title() {
            return GREEN + "<bold>Demandes de claim";
        }

        @Override
        protected Screen back() {
            return new ClaimsAdminMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            List<ClaimManager.Request> list = claims().requests();
            if (list.isEmpty()) {
                text("<gray>Aucune demande en attente.");
                return;
            }
            for (ClaimManager.Request r : list) {
                Faction f = plugin.applications().faction(r.faction());
                String tag = f == null ? "<gray>[?]" : f.tag();
                button(Icon.of(r.founding() ? Material.NETHER_STAR : Material.PAPER), tag + " <white>" + r.x() + ", " + r.z(), List.of(
                        "<gray>Par <white>" + Text.escape(r.byName()), "<gray>Où : <white>" + Text.escape(r.place()),
                        r.founding() ? "<gold>Fondation du territoire" : "<gray>" + r.credits() + " crédit(s)", "", "<yellow>▸ Clic pour décider"),
                        () -> new RequestScreen(plugin, viewer, r.id()).open());
            }
        }
    }

    /** Une demande : y aller, accepter, refuser. */
    public static final class RequestScreen extends Screen {
        private final String id;

        public RequestScreen(XSMPPlugin plugin, Player viewer, String id) {
            super(plugin, viewer);
            this.id = id;
        }

        @Override
        protected String title() {
            return GREEN + "<bold>Demande " + id;
        }

        @Override
        protected Screen back() {
            return new ClaimsAdminMenu(plugin, viewer).new RequestsScreen();
        }

        @Override
        protected void build() {
            ClaimManager c = plugin.claims();
            ClaimManager.Request r = c.request(id);
            if (r == null) {
                text("<gray>Cette demande n'existe plus.");
                return;
            }
            Faction f = plugin.applications().faction(r.faction());
            text((f == null ? "<gray>[faction supprimée]" : f.tag()) + " <dark_gray>• <gray>par <white>" + Text.escape(r.byName()),
                    "<gray>Chunk <white>" + r.x() + ", " + r.z() + "</white> <dark_gray>(" + Text.escape(r.place()) + ")",
                    r.founding() ? "<gold>Fondation : " + r.itemAmount() + " × " + ClaimManager.itemName(material(r.item())) + " mis de côté"
                            : "<gray>" + r.credits() + " crédit(s) mis de côté");
            button(Icon.of(Material.ENDER_PEARL), "<white>Y aller", List.of("<gray>Téléportation au milieu du chunk."),
                    () -> teleport(this, viewer, r.world(), r.x(), r.z()));
            button(Icon.gui("icon/checkmark"), "<green><bold>✔ Accepter", List.of("<gray>Le chunk devient à la faction."), () -> {
                String error = c.accept(r, viewer.getName());
                ClaimsAdminMenu menu = new ClaimsAdminMenu(plugin, viewer);
                Screen next = menu.new RequestsScreen();
                if (error != null) {
                    next.fail(error);
                } else {
                    next.done("Chunk " + r.x() + ", " + r.z() + " donné à " + (f == null ? "la faction" : f.tag()) + ".");
                }
            });
            button(Icon.item("barrier"), "<red>✖ Refuser", List.of("<gray>L'objet / les crédits sont rendus.", "<gray>Tu peux donner un motif."),
                    () -> askText("Refuser la demande", List.of("<gray>Motif (facultatif) :"), "", 120, 1, reason -> {
                        c.refuse(r, viewer.getName(), reason.strip());
                        new ClaimsAdminMenu(plugin, viewer).new RequestsScreen().done("Demande refusée (rendue).");
                        return null;
                    }));
        }
    }

    private static Material material(String name) {
        Material m = Material.matchMaterial(name == null ? "" : name);
        return m == null ? Material.NETHER_STAR : m;
    }

    // ───────────────────────────── Une faction ─────────────────────────────

    /** Territoire et crédits d'une faction (aussi ouvert depuis le menu de la faction). */
    public static final class FactionClaims extends Screen {
        private final Faction faction;
        private final Screen parent;

        public FactionClaims(XSMPPlugin plugin, Player viewer, Faction faction, Screen parent) {
            super(plugin, viewer);
            this.faction = faction;
            this.parent = parent;
        }

        @Override
        protected String title() {
            return "<" + faction.color() + "><bold>⚑ " + Text.escape(faction.name()) + "</bold> <dark_gray>• <gray>Territoire";
        }

        @Override
        protected Screen back() {
            return parent;
        }

        @Override
        protected void build() {
            ClaimManager c = plugin.claims();
            if (faction.isWilderness()) {
                text("<gray>Wilderness = joueurs solo : pas de claims.");
                return;
            }
            String id = faction.id();
            text("<white>" + c.size(id) + "</white> <gray>chunk(s) <dark_gray>• <white>" + c.credits(id) + "</white> <gray>crédit(s) <dark_gray>• <gray>fondation "
                    + (c.founded(id) ? "<green>faite" : "<gold>à faire"));
            button(Icon.of(Material.EMERALD), "<white>Crédits <gray>" + c.credits(id), List.of("<gray>Chaque chunk après la fondation", "<gray>coûte "
                    + c.chunkCost() + " crédit(s).", "", "<yellow>▸ Clic pour changer"),
                    () -> askNumber("Crédits de " + faction.name(), List.of("<gray>Crédits de claim de la faction."), 0, 10_000, 1, c.credits(id), " cr.",
                            v -> c.setCredits(id, v)));
            button(Icon.of(Material.EMERALD_BLOCK), GREEN + "+5 crédits", List.of("<gray>Ajoute 5 crédits."), () -> {
                c.setCredits(id, c.credits(id) + 5);
                done("+5 crédits pour " + faction.tag() + "<green>.");
            });
            toggle(Icon.of(c.foundingItem()), "<white>Fondation faite", c.founded(id), List.of("<gray>Sans fondation, le 1er chunk coûte",
                    "<gray>" + c.foundingAmount() + " × " + ClaimManager.itemName(c.foundingItem()) + "."), v -> c.setFounded(id, v));
            Location l = viewer.getLocation();
            int cx = l.getBlockX() >> 4;
            int cz = l.getBlockZ() >> 4;
            String world = l.getWorld().getName();
            Faction here = c.owner(world, cx, cz);
            if (here == null) {
                button(Icon.of(faction.banner()), GREEN + "Claim ici (gratuit)", List.of("<gray>Donne le chunk où tu es", "<gray>(" + cx + ", " + cz + ") à " + faction.tag() + "<gray>."),
                        () -> {
                            c.claim(world, cx, cz, id);
                            done("Chunk " + cx + ", " + cz + " donné à " + faction.tag() + "<green>.");
                        });
            } else if (here.id().equals(id)) {
                button(Icon.item("barrier"), "<gold>Retirer le claim ici", List.of("<gray>Le chunk " + cx + ", " + cz + " redevient libre."), () -> {
                    c.unclaim(world, cx, cz);
                    done("Chunk " + cx + ", " + cz + " libéré.");
                });
            }
            List<Object[]> chunks = c.chunksOf(id);
            button(Icon.of(Material.FILLED_MAP), "<white>Chunks <gray>(" + chunks.size() + ")", List.of("<gray>Liste : y aller ou retirer.", "", "<yellow>▸ Clic pour ouvrir"),
                    () -> new ChunksScreen(0).open());
            if (!chunks.isEmpty()) {
                button(Icon.of(Material.LAVA_BUCKET), "<red>Tout retirer", () -> confirm("Retirer tout le territoire ?", List.of(
                        "<gray>Les " + chunks.size() + " chunk(s) de " + faction.tag() + " <gray>redeviennent libres."), "<red>Tout retirer", () -> {
                    int n = c.unclaimAll(id);
                    new FactionClaims(plugin, viewer, faction, parent).done(n + " chunk(s) retiré(s).");
                }));
            }
        }

        private final class ChunksScreen extends Screen {
            private static final int PER_PAGE = 16;
            private final int page;

            ChunksScreen(int page) {
                super(FactionClaims.this.plugin, FactionClaims.this.viewer);
                this.page = page;
            }

            @Override
            protected String title() {
                return "<" + faction.color() + "><bold>Chunks de " + Text.escape(faction.name());
            }

            @Override
            protected Screen back() {
                return new FactionClaims(plugin, viewer, faction, parent);
            }

            @Override
            protected void build() {
                List<Object[]> all = plugin.claims().chunksOf(faction.id());
                if (all.isEmpty()) {
                    text("<gray>Aucun chunk.");
                    return;
                }
                int pages = pages(all.size(), PER_PAGE);
                int p = Math.min(page, pages - 1);
                text("<gray>" + all.size() + " chunk(s)" + (pages > 1 ? " <dark_gray>• page " + (p + 1) + "/" + pages : ""));
                for (Object[] ch : slice(all, p, PER_PAGE)) {
                    String w = (String) ch[0];
                    int x = (int) ch[1];
                    int z = (int) ch[2];
                    button(Icon.of(Material.GRASS_BLOCK), "<white>" + x + ", " + z + " <dark_gray>" + Text.escape(w), List.of(
                            "<gray>Blocs " + (x * 16) + ".." + (x * 16 + 15) + ", " + (z * 16) + ".." + (z * 16 + 15), "", "<yellow>▸ Clic : y aller / retirer"),
                            () -> new ChunkScreen(w, x, z, p).open());
                }
                pager(p, pages, n -> new ChunksScreen(n).open());
            }
        }

        private final class ChunkScreen extends Screen {
            private final String world;
            private final int x;
            private final int z;
            private final int page;

            ChunkScreen(String world, int x, int z, int page) {
                super(FactionClaims.this.plugin, FactionClaims.this.viewer);
                this.world = world;
                this.x = x;
                this.z = z;
                this.page = page;
            }

            @Override
            protected String title() {
                return "<" + faction.color() + "><bold>Chunk " + x + ", " + z;
            }

            @Override
            protected Screen back() {
                return new ChunksScreen(page);
            }

            @Override
            protected void build() {
                text("<gray>Monde <white>" + Text.escape(world) + "</white> <dark_gray>• <gray>blocs " + (x * 16) + ", " + (z * 16));
                button(Icon.of(Material.ENDER_PEARL), "<white>Y aller", () -> teleport(this, viewer, world, x, z));
                button(Icon.item("barrier"), "<gold>Retirer ce claim", () -> {
                    plugin.claims().unclaim(world, x, z);
                    new ChunksScreen(page).done("Chunk " + x + ", " + z + " libéré.");
                });
            }
        }
    }

    // ───────────────────────────── Réglages ─────────────────────────────

    private final class SettingsScreen extends Screen {
        SettingsScreen() {
            super(ClaimsAdminMenu.this.plugin, ClaimsAdminMenu.this.viewer);
        }

        @Override
        protected String title() {
            return GREEN + "<bold>Réglages des claims";
        }

        @Override
        protected Screen back() {
            return new ClaimsAdminMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            ClaimManager c = claims();
            configToggle(Icon.of(Material.GREEN_BANNER), "<white>Claims", "claims.enabled", true,
                    List.of("<gray>Désactivés : plus de demandes", "<gray>ni de protection des territoires."), null);
            Material item = c.foundingItem();
            button(Icon.of(item), "<white>Objet de fondation : <gold>" + ClaimManager.itemName(item), List.of(
                    "<gray>Demandé pour le tout premier chunk", "<gray>d'une faction.", "", "<yellow>▸ Clic pour changer"), () -> {
                int i = ITEMS.indexOf(item);
                saveConfig("claims.first-item", ITEMS.get(Math.floorMod(i + 1, ITEMS.size())).name());
                refresh();
            });
            configNumber(Icon.of(Material.NETHER_STAR), "<white>Quantité", List.of("<gray>Nombre d'objets pour la fondation."),
                    "claims.first-item-amount", 1, 1, 64, 1, "", null);
            configNumber(Icon.of(Material.EMERALD), "<white>Coût d'un chunk", List.of("<gray>Crédits par chunk après la fondation."),
                    "claims.chunk-cost", 1, 0, 100, 1, " cr.", null);
            configNumber(Icon.of(Material.FILLED_MAP), "<white>Limite par faction", List.of("<gray>Chunks max par faction (0 = illimité)."),
                    "claims.max-chunks", 64, 0, 5000, 4, " ch.", null);
            configNumber(Icon.of(Material.WRITABLE_BOOK), "<white>Demandes en attente", List.of("<gray>Max par faction en même temps."),
                    "claims.max-pending", 3, 1, 20, 1, "", null);
            configToggle(Icon.of(Material.LEAD), "<white>Territoire d'un seul bloc", "claims.adjacent", true,
                    List.of("<gray>Un nouveau chunk doit toucher", "<gray>le territoire de la faction."), null);
            List<String[]> protections = new ArrayList<>();
            protections.add(new String[]{"build", "Construire / casser", "BRICKS"});
            protections.add(new String[]{"interact", "Coffres, portes, boutons", "CHEST"});
            protections.add(new String[]{"animals", "Animaux, villageois, cadres", "WHEAT"});
            protections.add(new String[]{"explosions", "Explosions", "TNT"});
            protections.add(new String[]{"fire", "Feu qui se propage", "FLINT_AND_STEEL"});
            for (String[] p : protections) {
                configToggle(Icon.of(Material.valueOf(p[2])), "<white>Protéger : " + p[1], "claims.protect." + p[0], true,
                        List.of("<gray>Dans un claim, les autres joueurs", "<gray>ne peuvent pas (sauf admins)."), null);
            }
        }
    }
}
