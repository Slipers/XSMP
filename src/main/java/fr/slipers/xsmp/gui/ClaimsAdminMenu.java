package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.claim.Ritual;
import fr.slipers.xsmp.claim.RitualTiers;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Territoires (menu admin) : demandes à valider, autel du rituel, territoire et crédits de chaque faction ou joueur, réglages. */
public final class ClaimsAdminMenu extends Screen {

    private static final String GREEN = "<#7bed9f>";
    private static final String GOLD = "<#ffd27f>";
    private static final String PINK = "<#ff7eb6>";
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
        Ritual ritual = plugin.ritual();
        int pending = c.requests().size();
        text((c.enabled() ? "<green>● Activés" : "<red>● Désactivés") + " <dark_gray>• <white>" + c.totalChunks() + "</white> <gray>chunk(s)"
                + (pending > 0 ? " <dark_gray>• " + GREEN + "✉ " + pending + " demande(s)" : ""),
                "<gray>Autel : " + (ritual.placed() ? "<white>" + Text.escape(ritual.altarLabel()) : GOLD + "pas encore bâti (/xsmp rituel placer)"));
        button(Icon.of(Material.WRITABLE_BOOK), (pending > 0 ? GREEN : "<white>") + "Demandes <gray>(" + pending + ")",
                List.of("<gray>Demandes de territoire à valider.", "", "<yellow>▸ Clic pour ouvrir"), () -> new RequestsScreen().open());
        button(Icon.of(Material.LODESTONE), GOLD + "Autel du rituel", List.of("<gray>Le bâtir ici, y aller, le retirer,", "<gray>donner un compas.", "",
                "<yellow>▸ Clic pour ouvrir"), () -> new AltarScreen(plugin, viewer).open());
        for (Faction f : plugin.applications().factions()) {
            if (f.isWilderness()) {
                continue;
            }
            button(Icon.of(f.banner()), f.tag() + " <gray>" + c.size(f.id()) + " ch. • " + c.credits(f.id()) + " cr.", List.of(
                    "<gray>Chunks : <white>" + c.size(f.id()), "<gray>Crédits : <white>" + c.credits(f.id()),
                    "<gray>Arpenteurs : <white>" + c.surveyorCount(f.id()), "", "<yellow>▸ Clic pour gérer"),
                    () -> new FactionClaims(plugin, viewer, f.id(), this).open());
        }
        for (String owner : c.owners()) {
            if (!ClaimManager.isPersonal(owner) || (c.size(owner) == 0 && c.credits(owner) == 0 && c.requestsOf(owner).isEmpty()
                    && c.openPacts(owner).isEmpty())) {
                continue;
            }
            UUID u = ClaimManager.personalUuid(owner);
            button(u == null ? Icon.of(Material.PLAYER_HEAD) : Icon.head(u), c.ownerTag(owner) + " <gray>" + c.size(owner) + " ch. • " + c.credits(owner) + " cr.",
                    List.of("<gray>Territoire perso (joueur sans faction).", "", "<yellow>▸ Clic pour gérer"),
                    () -> new FactionClaims(plugin, viewer, owner, this).open());
        }
        button(Icon.of(Material.COMPARATOR), "<white>Réglages", List.of("<gray>Rituel, coûts, limite, protections...", "", "<yellow>▸ Clic pour ouvrir"),
                () -> new SettingsScreen().open());
    }

    /** Téléporte l'admin au milieu d'un chunk (sur le bloc le plus haut). */
    static void teleport(Screen from, Player viewer, String world, int cx, int cz) {
        teleport(from, viewer, world, cx, cz, null);
    }

    /** Pareil, puis {@code after} (sur le thread principal) une fois l'admin arrivé. */
    static void teleport(Screen from, Player viewer, String world, int cx, int cz, Runnable after) {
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
            l.setYaw(viewer.getLocation().getYaw());
            viewer.teleportAsync(l).thenAccept(ok -> {
                if (after != null && Boolean.TRUE.equals(ok)) {
                    Bukkit.getScheduler().runTask(from.plugin, after);
                }
            });
        });
    }

    // ───────────────────────────── Demandes ─────────────────────────────

    private final class RequestsScreen extends Screen {
        RequestsScreen() {
            super(ClaimsAdminMenu.this.plugin, ClaimsAdminMenu.this.viewer);
        }

        @Override
        protected String title() {
            return GREEN + "<bold>Demandes de territoire";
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
                int unread = r.review().unreadByStaff();
                Application.Stage s = r.review().stage();
                button(Icon.of(r.ritual() ? Material.NETHER_STAR : Material.PAPER), claims().ownerTag(r.owner()) + " <white>" + r.size() + " chunk(s)"
                                + (unread > 0 ? " " + PINK + "✉ " + unread : ""), List.of(
                        "<gray>Par <white>" + Text.escape(r.byName()) + "</white> " + ClaimMenu.ago(r.at()), "<gray>Où : <white>" + Text.escape(r.place()),
                        "<gray>État : <" + s.color() + ">" + s.shortLabel(),
                        unread > 0 ? PINK + "✉ " + unread + " message(s) non lu(s)" : "<gray>" + r.review().messages().size() + " message(s)",
                        r.ritual() ? GOLD + "✦ Suit un rituel (" + r.stars() + " étoile(s))" : "<gray>" + r.credits() + " crédit(s)", "", "<yellow>▸ Clic pour décider"),
                        () -> new RequestScreen(plugin, viewer, r.id()).open());
            }
        }
    }

    /** La liste des demandes en attente (pour /xsmp claims demandes). */
    public static Screen requestsScreen(XSMPPlugin plugin, Player viewer) {
        return new ClaimsAdminMenu(plugin, viewer).new RequestsScreen();
    }

    /** Téléporte l'admin au milieu de la demande, puis lui montre ses chunks (particules bien visibles). */
    static void visit(Screen from, Player viewer, ClaimManager.Request r) {
        World w = Bukkit.getWorld(r.world());
        if (w == null) {
            from.fail("Le monde " + r.world() + " n'est pas chargé.");
            return;
        }
        from.close();
        XSMPPlugin plugin = from.plugin;
        long c = r.center();
        int cx = ClaimManager.chunkX(c);
        int cz = ClaimManager.chunkZ(c);
        int x = cx * 16 + 8;
        int z = cz * 16 + 8;
        w.getChunkAtAsync(cx, cz).thenRun(() -> {
            Location l = w.getEnvironment() == World.Environment.NETHER
                    ? new Location(w, x + 0.5, viewer.getLocation().getY(), z + 0.5)
                    : new Location(w, x + 0.5, w.getHighestBlockYAt(x, z) + 1, z + 0.5);
            l.setYaw(viewer.getLocation().getYaw());
            l.setPitch(-10);
            viewer.teleportAsync(l).thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (Boolean.TRUE.equals(ok) && plugin.claims().request(r.id()) != null) {
                    plugin.claims().highlight(viewer, r, HIGHLIGHT_SECONDS);
                }
            }));
        });
    }

    private static final int HIGHLIGHT_SECONDS = 60;

    /** Une demande : la voir, y aller, accepter, refuser. */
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
            c.markSeen(r);
            String tag = c.ownerTag(r.owner());
            text(tag + (ClaimManager.isPersonal(r.owner()) ? " <dark_gray>(sans faction)" : "") + " <dark_gray>• <gray>par <white>" + Text.escape(r.byName())
                            + "</white> " + ClaimMenu.ago(r.at()),
                    "<white>" + r.size() + "</white> <gray>chunk(s) dans <white>" + Text.escape(r.world()) + "</white> <gray>autour de <white>"
                            + (r.x() * 16 + 8) + ", " + (r.z() * 16 + 8),
                    "<gray>Chunks : " + ClaimMenu.chunkList(r.chunks(), 16),
                    "<gray>Territoire actuel : <white>" + c.size(r.owner()) + "</white> chunk(s) <dark_gray>• <gray>mis de côté : <white>" + r.credits() + "</white> crédit(s)",
                    r.ritual() ? GOLD + "✦ Suit le rituel de " + Text.escape(r.pacts().getFirst().byName()) + " (" + r.stars()
                            + " étoile(s))</#ffd27f> <gray>: un refus rend l'étoile et rompt le pacte." : "<gray>Agrandissement : un refus rend les crédits.");
            Application.Stage stage = r.review().stage();
            List<String> stageTip = new ArrayList<>();
            stageTip.add("<gray>Ce que voient les joueurs du territoire :");
            for (Application.Stage s : Application.Stage.values()) {
                stageTip.add((s == stage ? "<white>▶ " : "<dark_gray>  ") + "<" + s.color() + ">" + s.label());
            }
            stageTip.add("");
            stageTip.add("<yellow>▸ Clic pour choisir <dark_gray>(ils sont prévenus)");
            button(Icon.of(Material.SPYGLASS), "<white>Avancement : <" + stage.color() + ">" + stage.shortLabel(), stageTip,
                    () -> new StageScreen(plugin, viewer, id).open());
            int unread = r.review().unreadByStaff();
            int total = r.review().messages().size();
            button(Icon.of(Material.WRITABLE_BOOK), unread > 0 ? PINK + "<bold>✉ Discussion</bold> <white>(" + unread + " non lu" + (unread > 1 ? "s" : "") + ")"
                            : "<white>✉ Discussion" + (total > 0 ? " <gray>(" + total + ")" : ""),
                    List.of("<gray>Écrire aux joueurs du territoire", "<gray>(ils sont prévenus en jeu)."), () -> new Discussion(plugin, viewer, id, "").open());
            button(Icon.of(Material.ENDER_PEARL), "<white>Y aller et voir les chunks", List.of("<gray>Au milieu de la demande, avec ses",
                    "<gray>contours en particules pendant " + HIGHLIGHT_SECONDS + " s :", GOLD + "■ doré</#ffd27f> <gray>la demande, " + GREEN + "■ vert</#7bed9f> <gray>son territoire,",
                    "<#ff5e62>■ rouge</#ff5e62> <gray>les autres territoires."), () -> visit(this, viewer, r));
            if (c.highlighting(viewer)) {
                button(Icon.of(Material.GLASS), "<gray>Cacher les contours", () -> {
                    c.stopHighlight(viewer);
                    new RequestScreen(plugin, viewer, id).open();
                });
            } else if (viewer.getWorld().getName().equals(r.world())) {
                button(Icon.of(Material.GLOWSTONE_DUST), "<white>Montrer les chunks d'ici", List.of("<gray>Les contours sans te téléporter,", "<gray>visibles de loin."), () -> {
                    close();
                    c.highlight(viewer, r, HIGHLIGHT_SECONDS);
                });
            }
            if (r.size() > 1) {
                button(Icon.of(Material.FILLED_MAP), "<white>Les chunks <gray>(" + r.size() + ")", List.of("<gray>Aller voir chaque chunk."),
                        () -> new RequestChunks(plugin, viewer, id, 0).open());
            }
            button(Icon.gui("icon/checkmark"), "<green><bold>✔ Accepter", List.of("<gray>Les chunks rejoignent " + tag + "<gray>."), () -> {
                String error = c.accept(r, viewer.getName());
                Screen next = new ClaimsAdminMenu(plugin, viewer).new RequestsScreen();
                if (error != null) {
                    next.fail(error);
                } else {
                    next.done(r.size() + " chunk(s) donnés à " + tag + "<green>.");
                }
            });
            button(Icon.item("barrier"), "<red>✖ Refuser", List.of(r.ritual() ? "<gray>L'étoile est rendue, le pacte rompu." : "<gray>Les crédits sont rendus.",
                    "<gray>Tu peux donner un motif."), () -> askText("Refuser la demande", List.of("<gray>Motif (facultatif, envoyé au joueur) :"), "", 120, 1, reason -> {
                c.refuse(r, viewer.getName(), reason.strip());
                new ClaimsAdminMenu(plugin, viewer).new RequestsScreen().done("Demande refusée.");
                return null;
            }));
        }
    }

    /** Les chunks d'une demande, pour aller les voir. */
    private static final class RequestChunks extends Screen {
        private static final int PER_PAGE = 16;
        private final String id;
        private final int page;

        RequestChunks(XSMPPlugin plugin, Player viewer, String id, int page) {
            super(plugin, viewer);
            this.id = id;
            this.page = page;
        }

        @Override
        protected String title() {
            return GREEN + "<bold>Chunks de la demande " + id;
        }

        @Override
        protected Screen back() {
            return new RequestScreen(plugin, viewer, id);
        }

        @Override
        protected void build() {
            ClaimManager.Request r = plugin.claims().request(id);
            if (r == null) {
                text("<gray>Cette demande n'existe plus.");
                return;
            }
            int pages = pages(r.size(), PER_PAGE);
            int p = Math.min(page, pages - 1);
            text("<gray>" + r.size() + " chunk(s) dans <white>" + Text.escape(r.world()) + (pages > 1 ? " <dark_gray>• page " + (p + 1) + "/" + pages : ""));
            for (long k : slice(r.chunks(), p, PER_PAGE)) {
                int x = ClaimManager.chunkX(k);
                int z = ClaimManager.chunkZ(k);
                button(Icon.of(Material.GRASS_BLOCK), "<white>" + x + ", " + z, List.of("<gray>Blocs " + (x * 16) + ".." + (x * 16 + 15) + ", "
                        + (z * 16) + ".." + (z * 16 + 15), "", "<yellow>▸ Clic pour y aller"), () -> teleport(this, viewer, r.world(), x, z, () -> {
                    if (plugin.claims().request(id) != null) {
                        plugin.claims().highlight(viewer, r, HIGHLIGHT_SECONDS);
                    }
                }));
            }
            pager(p, pages, n -> new RequestChunks(plugin, viewer, id, n).open());
        }
    }

    /** Choisir l'avancement d'une demande (comme pour les candidatures). */
    private static final class StageScreen extends Screen {
        private final String id;

        StageScreen(XSMPPlugin plugin, Player viewer, String id) {
            super(plugin, viewer);
            this.id = id;
        }

        @Override
        protected String title() {
            return GREEN + "<bold>Avancement</bold> <dark_gray>• <white>demande " + id;
        }

        @Override
        protected Screen back() {
            return new RequestScreen(plugin, viewer, id);
        }

        @Override
        protected void build() {
            ClaimManager.Request r = plugin.claims().request(id);
            if (r == null) {
                text("<gray>Cette demande n'existe plus.");
                return;
            }
            text("<gray>Ce que voient les joueurs du territoire.", "<dark_gray>Ceux qui sont connectés sont prévenus tout de suite.");
            for (Application.Stage s : Application.Stage.values()) {
                boolean current = s == r.review().stage();
                button(Icon.NONE, "<" + s.color() + ">" + s.label() + (current ? " <white>◀" : ""), () -> {
                    if (!current) {
                        plugin.claims().setStage(r, s, viewer.getName());
                    }
                    new RequestScreen(plugin, viewer, id).open();
                });
            }
        }
    }

    /** La discussion avec les joueurs du territoire à propos d'une demande. */
    public static final class Discussion extends Screen {
        private static final int SHOWN = 10;
        private final String id;
        private final String draft;

        public Discussion(XSMPPlugin plugin, Player viewer, String id, String draft) {
            super(plugin, viewer);
            this.id = id;
            this.draft = draft == null ? "" : draft;
        }

        @Override
        protected String title() {
            return PINK + "<bold>✉ Discussion</bold> <dark_gray>• <white>demande " + id;
        }

        @Override
        protected Screen back() {
            return new RequestScreen(plugin, viewer, id);
        }

        @Override
        protected int columns() {
            return 1;
        }

        @Override
        protected int buttonWidth() {
            return 200;
        }

        @Override
        protected void build() {
            ClaimManager c = plugin.claims();
            ClaimManager.Request r = c.request(id);
            if (r == null) {
                text("<gray>Cette demande n'existe plus (acceptée, refusée ou annulée).");
                return;
            }
            ClaimManager.Review v = r.review();
            long readBefore = v.staffReadAt();
            c.markStaffRead(r);
            long online = c.members(r.owner()).stream().filter(u -> Bukkit.getPlayer(u) != null).count();
            text(c.ownerTag(r.owner()) + " <dark_gray>• <white>" + r.size() + "</white> <gray>chunk(s) <dark_gray>• <" + v.stage().color() + ">" + v.stage().shortLabel(),
                    online > 0 ? "<green>● " + online + " joueur(s) du territoire en ligne <gray>: ils reçoivent ton message tout de suite."
                            : "<gray>● Personne du territoire en ligne : ils le verront à leur connexion.");
            List<Application.Message> list = v.messages();
            text("");
            if (list.isEmpty()) {
                text("<dark_gray>Aucun message pour l'instant.");
            }
            if (list.size() > SHOWN) {
                text("<dark_gray>(" + (list.size() - SHOWN) + " message(s) plus ancien(s))");
            }
            for (Application.Message m : list.subList(Math.max(0, list.size() - SHOWN), list.size())) {
                boolean fresh = !m.staff() && m.at() > readBefore;
                String who = m.staff() ? "<#7fb2ff><bold>" + Text.escape(m.author()) + "</bold> <dark_gray>(admin)" : PINK + "<bold>" + Text.escape(m.author()) + "</bold>";
                text(who + " <dark_gray>· " + ClaimMenu.ago(m.at()) + (fresh ? " <gold>● nouveau" : ""), "<white>" + Text.escape(m.text()), "");
            }
            if (v.playerStreak() >= ClaimManager.MAX_PLAYER_STREAK) {
                text("<dark_gray>Les joueurs attendent ta réponse pour pouvoir réécrire.");
            }
            textInput("msg", "<gray>Ton message au territoire", draft, ClaimManager.MESSAGE_LENGTH, 3);
            boolean attention = v.stage() == Application.Stage.ATTENTION;
            if (!attention) {
                boolInput("attention", "<#ff9f43>Passer en « " + Application.Stage.ATTENTION.label() + " »", false);
            }
            submit(Icon.gui("icon/checkmark"), GREEN + "<bold>✉ Envoyer", view -> {
                String input = view == null ? null : view.getText("msg");
                input = input == null ? "" : input.strip();
                if (input.isEmpty()) {
                    new Discussion(plugin, viewer, id, "").fail("Écris ton message avant de l'envoyer.");
                    return;
                }
                ClaimManager.Request now = c.request(id);
                if (now == null) {
                    new Discussion(plugin, viewer, id, input).fail("Cette demande n'existe plus.");
                    return;
                }
                Boolean flag = attention || view == null ? Boolean.FALSE : view.getBoolean("attention");
                c.staffMessage(now, viewer.getName(), input, Boolean.TRUE.equals(flag));
                new Discussion(plugin, viewer, id, "").done("Message envoyé" + (online > 0 ? " : ils le lisent en ce moment." : " : ils le verront à leur connexion."));
            });
            if (attention) {
                button(Icon.of(Material.SPYGLASS), "<gray>Repasser « " + Application.Stage.REVIEWING.shortLabel() + " »",
                        List.of("<gray>Quand tu as eu tes réponses.", "<dark_gray>(les joueurs sont prévenus)"), () -> {
                            c.setStage(r, Application.Stage.REVIEWING, viewer.getName());
                            new Discussion(plugin, viewer, id, "").done("Demande repassée en examen.");
                        });
            }
        }
    }

    // ───────────────────────────── Autel ─────────────────────────────

    /** L'autel du rituel : le bâtir, y aller, le retirer, donner un compas. */
    public static final class AltarScreen extends Screen {

        public AltarScreen(XSMPPlugin plugin, Player viewer) {
            super(plugin, viewer);
        }

        @Override
        protected String title() {
            return GOLD + "<bold>✦ Autel du rituel";
        }

        @Override
        protected Screen back() {
            return new ClaimsAdminMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            Ritual ritual = plugin.ritual();
            boolean placed = ritual.placed();
            text(placed ? "<gray>Autel : <white>" + Text.escape(ritual.altarLabel()) : "<gray>Pas encore d'autel : place-toi où tu veux le bâtir.",
                    "<gray>L'Observatoire du Géomètre : 11×11, quartz et cuivre,", "<gray>magnétite au centre. Protégé, et personne ne peut",
                    "<gray>claim les chunks qu'il touche.");
            button(Icon.of(Material.QUARTZ_BRICKS), GOLD + (placed ? "Le rebâtir ici" : "Le bâtir ici"), List.of("<gray>Le sol sous tes pieds devient celui", "<gray>de l'autel.", "",
                    "<yellow>▸ Clic pour confirmer"), () -> {
                List<String> warn = new ArrayList<>(List.of("<gray>Les blocs autour de toi (rayon 5,", "<gray>8 de haut) seront remplacés."));
                if (placed) {
                    warn.add("<gold>L'ancien autel reste mais n'est plus protégé.");
                }
                confirm("Bâtir l'autel ici ?", warn, GOLD + "<bold>✦ Bâtir", () -> {
                    String error = ritual.place(viewer);
                    if (error != null) {
                        new AltarScreen(plugin, viewer).fail(error);
                    } else {
                        Text.send(viewer, "<prefix><#ffd27f>✦ L'autel du rituel est bâti.</#ffd27f> <gray>Les boussoles pointent vers lui.");
                    }
                });
            });
            if (placed) {
                button(Icon.of(Material.ENDER_PEARL), "<white>Y aller", () -> {
                    close();
                    Location l = ritual.altarLocation();
                    viewer.teleportAsync(l.clone().add(0, -1, 3).setDirection(l.toVector().subtract(l.clone().add(0, -1, 3).toVector())));
                });
                button(Icon.item("barrier"), "<red>Retirer la protection", List.of("<gray>Les blocs restent (tu peux les casser),", "<gray>plus de rituel ni de boussole."),
                        () -> confirm("Retirer l'autel ?", List.of("<gray>Plus de rituel tant qu'un autre", "<gray>autel n'est pas bâti."), "<red>Retirer", () -> {
                            ritual.remove();
                            new AltarScreen(plugin, viewer).done("Autel retiré.");
                        }));
            }
            button(ClaimMenu.compassIcon(plugin), "<white>Donner un compas", List.of("<gray>Le joueur peut borner le territoire", "<gray>de sa faction sans refaire le rituel."),
                    () -> askText("Donner un compas", List.of("<gray>Pseudo du joueur (connecté) :"), "", 16, 1, name -> {
                        Player target = Bukkit.getPlayerExact(name.strip());
                        if (target == null) {
                            return "Joueur introuvable (il doit être connecté).";
                        }
                        ritual.grantCompass(target);
                        new AltarScreen(plugin, viewer).done("Compas donné à " + Text.escape(target.getName()) + ".");
                        return null;
                    }));
            button(Icon.of(Material.WRITTEN_BOOK), "<white>Recevoir le livre", List.of("<gray>Le Traité de l'Arpenteur."), () -> {
                close();
                ritual.giveBook(viewer);
            });
        }
    }

    // ───────────────────────────── Un territoire ─────────────────────────────

    /** Territoire et crédits d'une faction ou d'un joueur sans faction (aussi ouvert depuis le menu de la faction). */
    public static final class FactionClaims extends Screen {
        private final String owner;
        private final Screen parent;

        public FactionClaims(XSMPPlugin plugin, Player viewer, Faction faction, Screen parent) {
            this(plugin, viewer, faction.id(), parent);
        }

        public FactionClaims(XSMPPlugin plugin, Player viewer, String owner, Screen parent) {
            super(plugin, viewer);
            this.owner = owner;
            this.parent = parent;
        }

        @Override
        protected String title() {
            return plugin.claims().ownerTag(owner) + " <dark_gray>• <gray>Territoire";
        }

        @Override
        protected Screen back() {
            return parent;
        }

        @Override
        protected void build() {
            ClaimManager c = plugin.claims();
            Faction f = plugin.applications().faction(owner);
            if (f != null && f.isWilderness()) {
                text("<gray>Wilderness = joueurs solo : chacun a son territoire perso.");
                return;
            }
            String tag = c.ownerTag(owner);
            text("<white>" + c.size(owner) + "</white> <gray>chunk(s) <dark_gray>• <white>" + c.credits(owner) + "</white> <gray>crédit(s) <dark_gray>• <white>"
                    + c.surveyorCount(owner) + "</white> <gray>arpenteur(s)");
            int open = c.openPacts(owner).size();
            if (open > 0) {
                text(GOLD + "✦ " + open + " offrande(s) au rituel, demande pas encore envoyée.");
            }
            RitualTiers.Offering next = plugin.ritual().offering(owner);
            button(Icon.of(next.item()), GOLD + "Paliers du rituel <gray>(" + Ritual.stageLabel(next) + ")", List.of(
                    "<gray>Prochaine offrande : <white>" + Text.escape(next.label()), "", "<yellow>▸ Clic : voir, remettre à l'Étoile, ±1 palier"),
                    () -> new RitualTiersMenu(plugin, viewer, owner, new FactionClaims(plugin, viewer, owner, parent), true).open());
            button(Icon.of(Material.EMERALD), "<white>Crédits <gray>" + c.credits(owner), List.of("<gray>Chaque chunk coûte " + c.chunkCost() + " crédit(s).", "",
                    "<yellow>▸ Clic pour changer"), () -> askNumber("Crédits", List.of("<gray>Crédits de territoire de " + tag + "<gray>."), 0, 10_000, 1, c.credits(owner),
                    " cr.", v -> c.setCredits(owner, v)));
            int gift = plugin.ritual().creditsPerItem();
            button(Icon.of(Material.EMERALD_BLOCK), GREEN + "+" + gift + " crédits", List.of("<gray>Comme une étoile offerte (sans pacte)."), () -> {
                c.setCredits(owner, c.credits(owner) + gift);
                done("+" + gift + " crédits pour " + tag + "<green>.");
            });
            Location l = viewer.getLocation();
            int cx = l.getBlockX() >> 4;
            int cz = l.getBlockZ() >> 4;
            String world = l.getWorld().getName();
            String here = c.ownerId(world, cx, cz);
            if (here == null) {
                button(Icon.of(f == null ? Material.WHITE_BANNER : f.banner()), GREEN + "Claim ici (gratuit)", List.of("<gray>Donne le chunk où tu es",
                        "<gray>(" + cx + ", " + cz + ") à " + tag + "<gray>."), () -> {
                    c.claim(world, cx, cz, owner);
                    done("Chunk " + cx + ", " + cz + " donné à " + tag + "<green>.");
                });
            } else if (here.equals(owner)) {
                button(Icon.item("barrier"), "<gold>Retirer le claim ici", List.of("<gray>Le chunk " + cx + ", " + cz + " redevient libre."), () -> {
                    c.unclaim(world, cx, cz);
                    done("Chunk " + cx + ", " + cz + " libéré.");
                });
            }
            List<Object[]> chunks = c.chunksOf(owner);
            button(Icon.of(Material.FILLED_MAP), "<white>Chunks <gray>(" + chunks.size() + ")", List.of("<gray>Liste : y aller ou retirer.", "", "<yellow>▸ Clic pour ouvrir"),
                    () -> new ChunksScreen(0).open());
            if (!chunks.isEmpty()) {
                button(Icon.of(Material.LAVA_BUCKET), "<red>Tout retirer", () -> confirm("Retirer tout le territoire ?", List.of(
                        "<gray>Les " + chunks.size() + " chunk(s) de " + tag + " <gray>redeviennent libres."), "<red>Tout retirer", () -> {
                    int n = c.unclaimAll(owner);
                    new FactionClaims(plugin, viewer, owner, parent).done(n + " chunk(s) retiré(s).");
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
                return "<white><bold>Chunks de </bold>" + plugin.claims().ownerTag(owner);
            }

            @Override
            protected Screen back() {
                return new FactionClaims(plugin, viewer, owner, parent);
            }

            @Override
            protected void build() {
                List<Object[]> all = plugin.claims().chunksOf(owner);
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
                return "<white><bold>Chunk " + x + ", " + z;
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
            return GREEN + "<bold>Réglages des territoires";
        }

        @Override
        protected Screen back() {
            return new ClaimsAdminMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            Ritual ritual = plugin.ritual();
            configToggle(Icon.of(Material.GREEN_BANNER), "<white>Territoires", "claims.enabled", true,
                    List.of("<gray>Désactivés : plus de rituel, de demandes", "<gray>ni de protection des territoires."), null);
            Material item = ritual.item();
            button(Icon.of(item), "<white>Offrande : " + GOLD + ClaimManager.itemName(item), List.of(
                    "<gray>L'objet à jeter sur l'autel.", "", "<yellow>▸ Clic pour changer"), () -> {
                int i = ITEMS.indexOf(item);
                saveConfig("claims.ritual.item", ITEMS.get(Math.floorMod(i + 1, ITEMS.size())).name());
                refresh();
            });
            configNumber(Icon.of(Material.EMERALD), "<white>Crédits de l'Étoile", List.of("<gray>Crédits de territoire du premier rituel."),
                    "claims.ritual.credits-per-item", 32, 1, 512, 4, " cr.", null);
            List<RitualTiers.Offering> tiers = ritual.tiers();
            String tierList = String.join(", ", tiers.stream().map(o -> o.item().name() + ":" + o.amount()).toList());
            button(Icon.of(Material.DIAMOND), "<white>Paliers après l'Étoile <gray>(" + tiers.size() + ")", List.of(
                    "<gray>Ce que l'autel demande ensuite, dans l'ordre.", "<gray>Au-delà du dernier, la quantité double.",
                    "", "<yellow>▸ Clic pour modifier"), () -> askText("Paliers du rituel", List.of(
                    "<gray>Une offrande par palier, séparées par des virgules :", "<white>MATIÈRE:quantité <dark_gray>(ex. IRON_INGOT:32, DIAMOND:16)",
                    "<dark_gray>Vide = paliers par défaut."), tierList, 600, 4, s -> {
                List<String> lines = new ArrayList<>();
                for (String part : s.split("[,;\\n]")) {
                    String line = part.strip();
                    if (line.isEmpty()) {
                        continue;
                    }
                    RitualTiers.Offering o = RitualTiers.parseLine(line, 1, 1);
                    if (o == null) {
                        return "Palier invalide : " + line + " (attendu MATIÈRE:quantité, ex. DIAMOND:16).";
                    }
                    lines.add(o.item().name() + ":" + o.amount());
                }
                saveConfig("claims.ritual.tiers", lines.isEmpty() ? RitualTiers.DEFAULT : lines);
                return null;
            }));
            configNumber(Icon.of(Material.IRON_INGOT), "<white>Crédits par palier", List.of("<gray>Crédits donnés par chaque palier", "<gray>après l'Étoile."),
                    "claims.ritual.credits-per-tier", 1, 0, 64, 1, " cr.", null);
            configToggle(Icon.of(Material.IRON_SWORD), "<white>Gardiens de l'autel", "claims.ritual.battle", true,
                    List.of("<gray>3 vagues de mobs défendent chaque", "<gray>offrande (perdue si tous tombent).", "<gray>La 3e : Le Géomètre Déchu."), null);
            configNumber(Icon.of(Material.ZOMBIE_HEAD), "<white>Taille des vagues", List.of("<gray>Nombre de mobs des vagues, en %.",
                    "<gray>100 % avec 2 joueurs : 20 mobs, puis 23,", "<gray>puis 7 serviteurs 2 fois pendant le boss.", "<dark_gray>Grandit avec les joueurs présents."),
                    "claims.ritual.battle-size", 100, 25, 400, 25, " %", null);
            configNumber(Icon.of(Material.CLOCK), "<white>Délai du Passage du Compas", List.of("<gray>Heures entre deux passages", "<gray>d'un même territoire (0 = aucun)."),
                    "claims.ritual.passage-cooldown-hours", 24, 0, 720, 1, " h", null);
            configToggle(Icon.of(Material.CLOCK), "<white>Seulement la nuit", "claims.ritual.night-only", true,
                    List.of("<gray>L'autel ne s'éveille qu'entre le", "<gray>coucher et le lever du soleil."), null);
            configNumber(Icon.of(Material.PLAYER_HEAD), "<white>Membres présents", List.of("<gray>Membres de la faction près de l'autel", "<gray>(1 pour un joueur solo)."),
                    "claims.ritual.min-members", 2, 1, 6, 1, "", null);
            configToggle(Icon.of(Material.BELL), "<white>Annonce au serveur", "claims.ritual.announce", true,
                    List.of("<gray>Rituel accompli, territoire accepté."), null);
            configToggle(Icon.of(Material.LIGHTNING_ROD), "<white>Éclair final", "claims.ritual.lightning", true,
                    List.of("<gray>Sans dégâts ni feu."), null);
            configToggle(Icon.of(Material.COMPASS), "<white>Boussoles vers l'autel", "claims.ritual.compasses", true,
                    List.of("<gray>Le spawn du monde ne change pas."), ritual::refreshCompasses);
            configToggle(Icon.of(Material.WRITTEN_BOOK), "<white>Livre du rituel", "claims.ritual.book", true,
                    List.of("<gray>Donné une fois à chaque joueur", "<gray>(à l'acceptation ou à la connexion)."), null);
            configNumber(Icon.of(Material.GOLD_NUGGET), "<white>Coût d'un chunk", List.of("<gray>Crédits par chunk."),
                    "claims.chunk-cost", 1, 0, 100, 1, " cr.", null);
            configNumber(Icon.of(Material.FILLED_MAP), "<white>Limite par territoire", List.of("<gray>Chunks max (0 = illimité)."),
                    "claims.max-chunks", 64, 0, 5000, 4, " ch.", null);
            configToggle(Icon.of(Material.LEAD), "<white>Territoire d'un seul bloc", "claims.adjacent", true,
                    List.of("<gray>Les chunks doivent se toucher", "<gray>et toucher le territoire."), null);
            List<String[]> protections = new ArrayList<>();
            protections.add(new String[]{"build", "Construire / casser", "BRICKS"});
            protections.add(new String[]{"interact", "Coffres, portes, boutons", "CHEST"});
            protections.add(new String[]{"animals", "Animaux, villageois, cadres", "WHEAT"});
            protections.add(new String[]{"explosions", "Explosions", "TNT"});
            protections.add(new String[]{"fire", "Feu qui se propage", "FLINT_AND_STEEL"});
            for (String[] p : protections) {
                configToggle(Icon.of(Material.valueOf(p[2])), "<white>Protéger : " + p[1], "claims.protect." + p[0], true,
                        List.of("<gray>Dans un territoire, les autres joueurs", "<gray>ne peuvent pas (sauf admins)."), null);
            }
        }
    }
}
