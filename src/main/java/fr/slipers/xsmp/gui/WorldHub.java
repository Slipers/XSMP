package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.duel.ArenaTheme;
import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.duel.Duels;
import fr.slipers.xsmp.duel.Kit;
import fr.slipers.xsmp.duel.MapPick;
import fr.slipers.xsmp.duel.Match;
import fr.slipers.xsmp.duel.Tier;
import fr.slipers.xsmp.feature.Christmas;
import fr.slipers.xsmp.feature.PlayerSettings;
import fr.slipers.xsmp.feature.PlayerSettings.Setting;
import fr.slipers.xsmp.feature.SurvivalStats;
import fr.slipers.xsmp.profile.ProfileManager;
import fr.slipers.xsmp.profile.ProfileManager.Profile;
import fr.slipers.xsmp.social.Friends;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import fr.slipers.xsmp.cosmetic.Cosmetic;
import fr.slipers.xsmp.cosmetic.CosmeticRig;
import fr.slipers.xsmp.cosmetic.Cosmetics;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntConsumer;

/**
 * Prototype du menu plein écran, dans l'esprit des menus de hub : une barre sombre en haut (onglets, profil), des
 * colonnes titrées et des boutons gris façon Minecraft sur le monde, rien d'autre.
 */
final class WorldHub extends WorldMenu {

    enum Tab {
        PLAY("Jouer"),
        DUELS("Classement"),
        COSMETICS("Cosmétiques"),
        PROFILE("Profil"),
        FRIENDS("Amis"),
        INVENTORIES("Inventaires"),
        CHRISTMAS("Noël"),
        SETTINGS("Paramètres");

        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private static final Color CLEAR = Color.fromARGB(0, 0, 0, 0);
    // Tout est opaque sauf le voile : voir WorldMenu.rect
    private static final Color BAR = Color.fromARGB(255, 38, 38, 40);
    /** Grand panneau sombre (onglet Amis), avec son liseré clair. */
    private static final Color PANEL = Color.fromARGB(255, 24, 24, 26);
    private static final Color PANEL_EDGE = Color.fromARGB(255, 96, 96, 100);
    private static final Color TILE_EDGE = Color.fromARGB(255, 16, 16, 16);
    /** Logo : X rose, SMP bleu glacé (comme le logo du serveur). */
    private static final String LOGO = "<bold><#ff5c9e>X</#ff5c9e><#9edcff>SMP</#9edcff>";
    static final Color FRAME = Color.fromARGB(255, 0, 0, 0);
    static final Color BTN = Color.fromARGB(255, 112, 112, 112);
    static final Color BTN_HOVER = Color.fromARGB(255, 124, 124, 124);
    private static final Color BTN_LIGHT = Color.fromARGB(255, 165, 165, 165);
    private static final Color BTN_DARK = Color.fromARGB(255, 78, 78, 78);
    static final Color DARK = Color.fromARGB(255, 28, 28, 28);
    static final Color DARK_HOVER = Color.fromARGB(255, 44, 44, 44);
    private static final Color SEPARATOR = Color.fromARGB(255, 92, 92, 96);
    private static final Color TAB_HOVER = Color.fromARGB(255, 70, 70, 74);

    private static final double LABEL = 0.24;
    private static final double HEADER = 0.3;
    static final double BH = 0.1;

    private Tab tab;
    /** Onglet Amis : l'ami choisi, la page de la liste, « Retirer » en attente de confirmation. */
    private UUID friend;
    private int friendPage;
    private boolean confirmRemove;
    /** Onglet Inventaires : le profil choisi, « Supprimer » en attente de confirmation. */
    private String profileId;
    private boolean confirmDelete;
    /** Bandeau de mon défi envoyé : son texte et les secondes affichées (voir {@link #animate}). */
    private TextDisplay challengeLine;
    private long challengeLeft;
    /** Vote de la map : le temps qui reste (voir {@link #animate}). */
    private TextDisplay voteLine;
    private int voteLeft;

    WorldHub(XSMPPlugin plugin, Player viewer, NamespacedKey tag, Location eye, double room, double size, double speed,
             boolean calibrate, Tab tab) {
        super(plugin, viewer, tag, eye, room, size, speed, calibrate);
        this.tab = tabs().contains(tab) ? tab : tabs().getFirst();
    }

    void show(Tab t) {
        if (tabs().contains(t) && t != tab) {
            stopTyping();
            creating = false;
            tab = t;
            sound(Sound.ITEM_BOOK_PAGE_TURN, 0.5f, 1.2f);
            render();
        }
    }

    private List<Tab> tabs() {
        if (plugin.isLobby()) {
            // Lobby : les serveurs, les duels, les amis de tout le réseau, les réglages
            List<Tab> lobby = new ArrayList<>(List.of(Tab.PLAY, Tab.DUELS, Tab.COSMETICS, Tab.FRIENDS, Tab.SETTINGS));
            if (plugin.cosmetics() == null) {
                lobby.remove(Tab.COSMETICS);
            }
            if (!viewer.hasPermission("xsmp.friends")) {
                lobby.remove(Tab.FRIENDS);
            }
            if (plugin.duels() == null || !viewer.hasPermission("xsmp.duel")) {
                lobby.remove(Tab.DUELS);
            }
            return lobby;
        }
        List<Tab> list = new ArrayList<>(List.of(Tab.values()));
        list.remove(Tab.PLAY);
        list.remove(Tab.DUELS);
        list.remove(Tab.COSMETICS);
        if (!plugin.christmas().active()) {
            list.remove(Tab.CHRISTMAS);
        }
        if (plugin.friends() == null || !viewer.hasPermission("xsmp.friends")) {
            list.remove(Tab.FRIENDS);
        }
        if (!plugin.profiles().allowed(viewer)) {
            list.remove(Tab.INVENTORIES);
        }
        return list;
    }

    @Override
    protected void scroll(int direction) {
        if (mapRowsHidden > 0) {
            scrollMaps(direction);
            return;
        }
        List<Tab> list = tabs();
        show(list.get(Math.floorMod(list.indexOf(tab) + direction, list.size())));
    }

    @Override
    protected void draw() {
        challengeLine = null;
        voteLine = null;
        coin = null;
        if (tab != Tab.COSMETICS) {
            dropPreview();
        }
        mapRowsHidden = 0;
        mapsShown = false;
        // Pas de voile : le décor (grotte, Nether, End, Deep Dark) reste bien visible derrière le menu
        topBar();
        switch (tab) {
            case PLAY -> play();
            case DUELS -> ranking();
            case COSMETICS -> cosmetics();
            case PROFILE -> profile();
            case FRIENDS -> friends();
            case INVENTORIES -> inventories();
            case CHRISTMAS -> christmas();
            case SETTINGS -> settings();
        }
        if (mapRowsHidden == 0) {
            mapRow = -1; // la liste des maps n'est plus à l'écran
        }
        if (!mapsShown) {
            mapOrder = null;
        }
        tipLine(0, tab == Tab.PLAY ? -1.0 : -0.94, 0.21, mapRowsHidden > 0 ? MAPS_HINT : plugin.isLobby() ? LOBBY_HINT : HINT);
    }

    private static final String LOBBY_HINT = "<gray>Molette : changer d'onglet   <dark_gray>·</dark_gray>   <gray>Clic : choisir";
    private static final String MAPS_HINT = "<gray>Molette : voir les autres maps   <dark_gray>·</dark_gray>   <gray>Clic : choisir";
    private static final String HINT = "<gray>Accroupis-toi pour fermer   <dark_gray>·</dark_gray>   <gray>Molette : changer d'onglet";

    // ───────────────────────────── Éléments ─────────────────────────────

    /** Bouton gris façon Minecraft (cadre blanc au survol). Renvoie son texte, pour le changer sans tout redessiner. */
    TextDisplay button(double x, double y, double w, String label, String tip, Runnable action) {
        return button(x, y, w, BH, LABEL, label, tip, action);
    }

    /** Bouton gris de hauteur {@code h}, texte d'échelle {@code textScale}. */
    TextDisplay button(double x, double y, double w, double h, double textScale, String label, String tip, Runnable action) {
        hot(x, y, w, h, BTN, BTN_HOVER, FRAME, tip, action);
        double e = h * 0.08;
        rect(x, y + h / 2 - e / 2, w, e, 0.012, BTN_LIGHT);
        rect(x, y - h / 2 + e, w, 2 * e, 0.012, BTN_DARK);
        return fitText(x, y + 0.003, 0.02, "<white>" + label, textScale, w - 0.06);
    }

    /** Gros logo XSMP souligné, centré en y. */
    private void logo(double y, double scale) {
        text(0, y, 0.02, LOGO, scale);
        double w = textWidth("<bold>XSMP", scale);
        rect(0, y - scale * 0.17, w + 0.3, 0.014, 0.01, WHITE);
    }

    /** Grand panneau sombre à liseré clair (fond d'un onglet en colonnes). */
    private void panel(double y, double w, double h) {
        rect(0, y, w + 0.016, h + 0.016, 0.0005, PANEL_EDGE);
        rect(0, y, w, h, 0.001, PANEL);
    }

    /** Curseur sombre façon « Sensibilité » : clic à gauche du milieu = moins, à droite = plus. */
    private void slider(double x, double y, double w, String label, double fraction, String tip, IntConsumer step) {
        hot(x, y, w, BH, DARK, DARK_HOVER, FRAME, tip, () -> step.accept(cursorX() < x ? -1 : 1));
        double kw = 0.05;
        double kx = x - w / 2 + kw / 2 + Math.max(0, Math.min(1, fraction)) * (w - kw);
        rect(kx, y, kw, BH, 0.012, BTN);
        rect(kx, y + BH / 2 - BH * 0.04, kw, BH * 0.08, 0.014, BTN_LIGHT);
        fitText(x, y + 0.003, 0.02, "<white>" + label, LABEL, w - 0.06);
    }

    /** Case sombre non cliquable (une statistique). */
    private void stat(double x, double y, double w, String label) {
        rect(x, y, w + 0.016, BH + 0.016, 0.004, FRAME);
        rect(x, y, w, BH, 0.008, DARK);
        fitText(x, y + 0.003, 0.02, label, LABEL, w - 0.06);
    }

    void header(double x, double y, String label) {
        text(x, y, 0.02, "<white><bold>" + label, HEADER);
    }

    void separator(double x, double top, double bottom) {
        rect(x, (top + bottom) / 2, 0.006, top - bottom, 0.002, SEPARATOR);
    }

    // ───────────────────────────── Barre du haut ─────────────────────────────

    private void topBar() {
        double y = 0.95;
        rect(0, y, WIDTH, 0.2, 0.002, BAR);
        text(-WIDTH / 2 + 0.26, y, 0.02, LOGO, 0.28);

        double right = WIDTH / 2 - 0.1;
        head(right - 0.07, y, 0.02, viewer, 0.13);
        String me = "<white>" + Text.escape(viewer.getName());
        double nameScale = fit(me, 0.24, 0.42);
        rightText(right - 0.19, y + 0.03, 0.02, me, nameScale);
        rightText(right - 0.19, y - 0.038, 0.02, "<green>En ligne", 0.2);

        // Les onglets tiennent entre le logo et le pseudo, avec de l'air des deux côtés (centrés si la place le permet)
        double from = -WIDTH / 2 + 0.26 + textWidth(LOGO, 0.28) / 2 + 0.14;
        double to = right - 0.19 - Math.max(textWidth(me, nameScale), textWidth("<green>En ligne", 0.2)) - 0.14;
        List<Tab> list = tabs();
        double scale = 0.29;
        double gap = 0.2;
        double[] w = new double[list.size()];
        double total;
        while (true) {
            total = gap * (list.size() - 1);
            for (int i = 0; i < list.size(); i++) {
                w[i] = textWidth(list.get(i).label, scale);
                total += w[i] + 0.16;
            }
            if (total <= to - from || scale <= 0.2) {
                break;
            }
            if (gap > 0.06) {
                gap -= 0.02;
            } else {
                scale -= 0.01;
            }
        }
        double x0 = Math.max(from, Math.min(to - total, -total / 2));
        for (int i = 0; i < list.size(); i++) {
            Tab t = list.get(i);
            double x = x0 + (w[i] + 0.16) / 2;
            x0 += w[i] + 0.16 + gap;
            hot(x, y + 0.008, w[i] + 0.16, 0.13, CLEAR, TAB_HOVER, null, null, () -> show(t));
            text(x, y + 0.012, 0.02, "<white>" + t.label, scale);
            if (t == tab) {
                rect(x, y - 0.072, w[i] + 0.1, 0.011, 0.015, WHITE);
            }
        }
    }

    // ───────────────────────────── Onglet Profil ─────────────────────────────

    private void profile() {
        SurvivalStats.Survival s = SurvivalStats.of(plugin, viewer);
        double col = 1.24;
        double sw = 1.06;
        double[] rows = {0.46, 0.32, 0.18, 0.04};

        header(-col, 0.62, "Joueur");
        header(0, 0.62, "Activité");
        header(col, 0.62, "Combat");
        separator(-col / 2, 0.69, -0.42);
        separator(col / 2, 0.69, -0.42);

        head(-col, 0.34, 0.02, viewer, 0.3);
        fitText(-col, 0.07, 0.02, "<white><bold>" + Text.escape(viewer.getName()), 0.32, 1.1);
        text(-col, -0.05, 0.02, "<gray>" + SurvivalStats.ordinal(s.day()) + " jour sur le SMP", 0.22);
        button(-col, -0.3, 0.92, "Mes paramètres", null, () -> show(Tab.SETTINGS));

        String km = String.format(Locale.FRANCE, s.kilometers() >= 100 ? "%.0f" : "%.1f", s.kilometers());
        stat(0, rows[0], sw, "<gray>Temps de jeu : <white>" + Durations.playtime(s.playSeconds()));
        stat(0, rows[1], sw, "<gray>Distance : <white>" + km + " km");
        stat(0, rows[2], sw, "<gray>Blocs minés : <white>" + SurvivalStats.thousands(s.mined()));
        stat(0, rows[3], sw, "<gray>Diamants : <white>" + SurvivalStats.thousands(s.diamonds()));

        String deaths = s.deaths() + (s.deathRank() > 0 ? " <gray>(" + SurvivalStats.ordinal(s.deathRank()) + ")" : "");
        stat(col, rows[0], sw, "<gray>Joueurs tués : <white>" + SurvivalStats.thousands(s.playerKills()));
        stat(col, rows[1], sw, "<gray>Monstres tués : <white>" + SurvivalStats.thousands(s.mobKills()));
        stat(col, rows[2], sw, "<gray>Morts : <white>" + deaths);
    }

    // ───────────────────────────── Onglet Noël ─────────────────────────────

    // ───────────────────────────── Lobby : Jouer ─────────────────────────────

    /** Onglet Jouer : le serveur choisi (au centre du carrousel). */
    private int serverIndex;

    private static final Color[] TILES = {
            Color.fromARGB(255, 76, 175, 122), Color.fromARGB(255, 58, 166, 166), Color.fromARGB(255, 142, 59, 224),
            Color.fromARGB(255, 240, 85, 85), Color.fromARGB(255, 230, 230, 230)};

    /** Repère de la tuile « Duels » dans le carrousel de Jouer. */
    private static final Object DUELS_TILE = new Object();
    private static final Color DUEL_PINK = Color.fromARGB(255, 214, 72, 128);
    /** La tuile « SMP » (duel avec son stuff du SMP). */
    private static final Color SMP_GOLD = Color.fromARGB(255, 214, 168, 64);
    private static final Color SMP_OFF = Color.fromARGB(255, 22, 22, 22);

    /** Repère de la tuile « Training » : les duels contre un bot. */
    private static final Object TRAINING_TILE = new Object();
    private static final Color TRAINING_BLUE = Color.fromARGB(255, 70, 130, 226);
    private static final Color LOADING_PINK = Color.fromARGB(255, 255, 92, 158);
    private static final Color OWN_PURPLE = Color.fromARGB(255, 160, 110, 224);

    /** Les étapes dans Jouer : 0 le carrousel, 1 le kit, 2 les manches, 3 la map, 4 classé / non classé / défier (Training : le bot), 5 qui défier. */
    private int duelStep;
    /** Étapes de Training (contre un bot) au lieu de celles des duels. */
    private boolean training;
    /** L'atelier du kit perso, quand il est ouvert (par-dessus les étapes). */
    private KitWorkshop workshop;
    private int duelPage;

    private boolean duelsHere() {
        Duels d = plugin.duels();
        return d != null && d.isLobby() && viewer.hasPermission("xsmp.duel");
    }

    private static String rounds(int n) {
        return n == 1 ? "1 manche" : n + " manches";
    }

    /**
     * Onglet Jouer : les serveurs et les duels en losanges (carrousel). Au lobby, les duels s'y jouent aussi : le menu
     * par étapes, la file d'attente, le compte à rebours et le résultat d'un duel s'affichent ici.
     */
    private void play() {
        Duels d = duelsHere() ? plugin.duels() : null;
        if (d == null) {
            carousel(null, false);
            return;
        }
        UUID me = viewer.getUniqueId();
        Match m = d.match(me);
        if (m != null && (m.state() == Match.State.WAITING || m.state() == Match.State.VOTING || m.state() == Match.State.COUNTDOWN)) {
            panel(-0.06, WIDTH - 0.2, 1.56);
            duelStarting(d, m);
            return;
        }
        Duels.Result r = d.result(me);
        if (r != null) {
            panel(-0.06, WIDTH - 0.2, 1.56);
            duelResult(d, r);
            return;
        }
        boolean banner = duelBanner(d);
        Duels.QueueEntry q = d.queued(me);
        if (q != null) {
            duelQueued(d, q);
        } else if (duelStep > 0) {
            duelWizard(d);
        } else {
            carousel(d, banner);
        }
    }

    /** Les serveurs du réseau (et les duels) en losanges : le choisi au centre, plus grand ; son état et son bouton dessous. */
    private void carousel(Duels d, boolean banner) {
        fr.slipers.xsmp.net.Network net = plugin.network();
        List<Object> list = new ArrayList<>();
        if (net != null && net.active()) {
            net.servers().stream().filter(s -> !s.lobby()).forEach(list::add);
        }
        if (d != null) {
            int at = Math.min(1, list.size()); // juste après le SMP
            list.add(at, DUELS_TILE);
            list.add(at + 1, TRAINING_TILE);
        }
        if (banner) {
            logo(0.5, 0.62);
        } else {
            logo(0.58, 0.85);
        }
        if (list.isEmpty()) {
            fitText(0, 0.05, 0.02, "<gray>Aucun serveur à rejoindre pour le moment.", 0.28, 3.4);
            fitText(0, -0.1, 0.02, "<dark_gray>Le lobby attend d'être relié au proxy (voir le guide d'installation).", 0.2, 3.4);
            return;
        }
        serverIndex = Math.max(0, Math.min(serverIndex, list.size() - 1));
        double ty = -0.1;
        // Juste après un clic : chaque tuile glisse de son ancienne place à la nouvelle
        int slide = slideFrom < 0 ? 0 : serverIndex - slideFrom;
        slideFrom = -1;
        for (int i = 0; i < list.size(); i++) {
            int off = i - serverIndex;
            int before = off + slide;
            if (Math.abs(off) > 2 && Math.abs(before) > 2) {
                continue;
            }
            boolean leaving = Math.abs(off) > 2; // elle sort : encore là le temps de disparaître
            int at = leaving ? before : off;
            Object o = list.get(i);
            boolean picked = at == 0;
            double x = tileX(at);
            double diag = tileDiagonal(at);
            Color c;
            Material icon;
            String name;
            String count;
            if (o == DUELS_TILE) {
                c = DUEL_PINK;
                icon = Material.DIAMOND_SWORD;
                name = "Duels";
                int n = d.playing();
                count = n + " EN DUEL";
            } else if (o == TRAINING_TILE) {
                c = TRAINING_BLUE;
                icon = Material.TARGET;
                name = "Training";
                count = d.training() + " EN TRAINING";
            } else {
                fr.slipers.xsmp.net.Network.ServerEntry s = (fr.slipers.xsmp.net.Network.ServerEntry) o;
                c = tileColor(s, i);
                icon = s.lobby() ? Material.COMPASS : Material.GRASS_BLOCK;
                name = s.display();
                count = s.online() + (s.online() > 1 ? " JOUEURS" : " JOUEUR");
            }
            String n = Text.escape(name);
            int tile = i;
            TextDisplay[] plate;
            if (leaving) {
                plate = new TextDisplay[]{diamond(x, ty, diag + 0.04, 0.004, TILE_EDGE), diamond(x, ty, diag, 0.008, c)};
            } else {
                plate = hotDiamond(x, ty, diag, c, lighter(c), picked ? WHITE : TILE_EDGE,
                        picked ? (o == DUELS_TILE ? "<gray>Clique sur <white>Jouer</white> pour choisir ton duel."
                                : o == TRAINING_TILE ? "<gray>Clique sur <white>S'entraîner</white> pour choisir ton bot." : "<gray>Clique sur <white>Rejoindre</white> pour y aller.")
                                : "<gray>Clique pour choisir <white>" + n + "</white>.", () -> choose(tile));
            }
            ItemDisplay image = item(x, ty, 0.03, new ItemStack(icon), diag * 0.55);
            TextDisplay title = fitText(x, -0.5, 0.02, "<bold><" + hex(lighter(c)) + ">" + n, picked ? 0.3 : 0.25, 0.62);
            TextDisplay below = fitText(x, -0.58, 0.02, "<gray>" + count, 0.2, 0.62);
            if (slide != 0) {
                double size = tileDiagonal(before) / diag;
                double then = tileDiagonal(off) / diag;
                for (TextDisplay p : plate) {
                    glide(p, x, ty, p == plate[0] ? 0.004 : 0.008, new double[]{tileX(before), ty, size}, new double[]{tileX(off), ty, then});
                }
                glide(image, x, ty, 0.03, new double[]{tileX(before), ty, size}, new double[]{tileX(off), ty, then});
                double nameSize = tileName(before) / tileName(at);
                double nameThen = tileName(off) / tileName(at);
                glide(title, x, -0.5, 0.02, new double[]{tileX(before), -0.5, nameSize}, new double[]{tileX(off), -0.5, nameThen});
                glide(below, x, -0.58, 0.02, new double[]{tileX(before), -0.58, Math.min(1, nameSize)}, new double[]{tileX(off), -0.58, Math.min(1, nameThen)});
            }
        }
        if (list.size() > 1) {
            button(-1.68, ty, 0.16, 0.22, 0.32, "<", "<gray>Précédent", () -> choose(Math.max(0, serverIndex - 1)));
            button(1.68, ty, 0.16, 0.22, 0.32, ">", "<gray>Suivant", () -> choose(Math.min(list.size() - 1, serverIndex + 1)));
        }

        Object picked = list.get(serverIndex);
        if (picked == DUELS_TILE) {
            int queued = d.queueSize();
            fitText(0, -0.7, 0.02, "<#ff8fb8>⚔ " + d.playing() + " en duel <dark_gray>·</dark_gray> <gray>" + queued + " en file d'attente", 0.23, 3.2);
            button(0, -0.85, 0.72, 0.13, 0.28, "Jouer", "<gray>Choisis ton kit, les manches,\n<gray>puis classé, non classé ou un joueur à défier.", () -> {
                duelStep = 1;
                training = false;
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.3f);
                render();
            });
            return;
        }
        if (picked == TRAINING_TILE) {
            fitText(0, -0.7, 0.02, "<#8fb8ff>◎ Contre un bot <dark_gray>·</dark_gray> <gray>4 difficultés, rien ne compte dans tes stats", 0.23, 3.2);
            button(0, -0.85, 0.72, 0.13, 0.28, "S'entraîner", "<gray>Choisis ton kit, les manches, la map,\n<gray>puis la difficulté du bot.", () -> {
                duelStep = 1;
                training = true;
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.3f);
                render();
            });
            return;
        }
        fr.slipers.xsmp.net.Network.ServerEntry s = (fr.slipers.xsmp.net.Network.ServerEntry) picked;
        String state;
        if (!s.up()) {
            state = "<red>● Hors ligne <dark_gray>(redémarrage ?)";
        } else if (s.open()) {
            state = "<green>● Ouvert";
        } else {
            state = "<gold>● Fermé" + (s.opensAt() > 0 ? " <gray>· rouvre " + reopen(s.opensAt()) : "");
        }
        java.util.Set<UUID> mine = plugin.friends() == null ? java.util.Set.of() : plugin.friends().friendIds(viewer.getUniqueId());
        long friendsThere = mine.stream().filter(u -> s.name().equals(net.serverOf(u))).count();
        if (friendsThere > 0) {
            state += "   <#ff6b81>♥ " + friendsThere + (friendsThere > 1 ? " amis dessus" : " ami dessus");
        }
        fitText(0, -0.7, 0.02, state, 0.23, 3.2);
        String tip = !s.up() ? "<gray>Ce serveur ne répond pas pour le moment." : s.open() ? "<gray>Aller sur " + Text.escape(s.display()) + "."
                : "<gray>Fermé au public : seuls les joueurs autorisés peuvent entrer.";
        // Le SMP est sur candidature : on candidate d'ici (le SMP garde les dossiers)
        fr.slipers.xsmp.apply.ApplicationManager.Gate gate = !s.lobby() && plugin.applications() != null ? plugin.applications().gate(viewer) : null;
        if (gate != null) {
            button(0, -0.85, 0.9, 0.13, 0.28, gate.action() == null ? "<gray>" + gate.label() : gate.label(), gate.tip(), () -> {
                if (gate.action() != null) {
                    sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.2f);
                    gate.action().run();
                }
            });
            return;
        }
        button(0, -0.85, 0.72, 0.13, 0.28, s.up() ? "Rejoindre" : "Indisponible", tip, () -> {
            if (s.up()) {
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.2f);
                net.connect(viewer, s.name());
            }
        });
    }

    /** La tuile choisie avant le dernier clic, pour l'animation (-1 : pas d'animation). */
    private int slideFrom = -1;

    private void choose(int i) {
        if (i != serverIndex) {
            slideFrom = serverIndex;
            serverIndex = i;
            sound(Sound.ENTITY_BREEZE_SLIDE, 0.12f, 1.8f);
            pickSound();
            render();
        }
    }

    /** Place d'une tuile du carrousel, selon son rang depuis le centre ; au-delà de 2, elle est cachée au bord. */
    private static double tileX(int off) {
        int a = Math.abs(off);
        return Math.signum(off) * (a == 0 ? 0 : a == 1 ? 0.72 : a == 2 ? 1.3 : 1.56);
    }

    private static double tileDiagonal(int off) {
        int a = Math.abs(off);
        return a == 0 ? 0.6 : a <= 2 ? 0.42 : 0.001;
    }

    private static double tileName(int off) {
        int a = Math.abs(off);
        return a == 0 ? 0.3 : a <= 2 ? 0.25 : 0.001;
    }

    /** Un défi reçu (ou le mien, en attente) : bandeau en haut de Jouer, avec ses boutons. Vrai s'il est affiché. */
    private boolean duelBanner(Duels d) {
        UUID me = viewer.getUniqueId();
        List<Duels.Challenge> incoming = d.incoming(me);
        Duels.Outgoing o = d.outgoing(me);
        long left = o == null ? 0 : Duels.secondsLeft(o.at(), System.currentTimeMillis());
        if (incoming.isEmpty() && left == 0) {
            return false;
        }
        double y = 0.74;
        double w = 2.6;
        rect(0, y, w + 0.016, 0.146, 0.004, DUEL_PINK);
        rect(0, y, w, 0.13, 0.006, DARK);
        if (!incoming.isEmpty()) {
            Duels.Challenge c = incoming.getFirst();
            String n = Text.escape(c.fromName());
            String more = incoming.size() > 1 ? " <dark_gray>(+" + (incoming.size() - 1) + ")" : "";
            fitText(-0.38, y + 0.003, 0.02, "<#ff8fb8>⚔ <white>" + n + "</white> <gray>te défie · " + c.kit().colored()
                    + (c.kit().stake() ? (c.mise() ? " <gold>avec mise" : " <gray>sans mise") : "") + " <gray>· " + rounds(c.rounds())
                    + " · " + c.map().label() + more,
                    0.21, 1.72);
            button(0.72, y, 0.36, "<green>Accepter", "<gray>Accepter le duel de " + n
                    + (c.fromServer() != null ? " (depuis " + Text.escape(c.fromServer()) + ")" : "") + ".", () -> bar(d.accept(viewer, c.fromName())));
            button(1.1, y, 0.36, "<red>Refuser", "<gray>Refuser le duel de " + n + ".", () -> bar(d.deny(viewer, c.fromName())));
        } else {
            challengeLeft = left;
            challengeLine = fitText(-0.2, y + 0.003, 0.02, challengeText(o, left), 0.21, 2.1);
            button(1.1, y, 0.36, "Annuler", "<gray>Annuler mon défi.", () -> d.cancelOutgoing(viewer));
        }
        return true;
    }

    private static String challengeText(Duels.Outgoing o, long left) {
        return "<gray>Défi envoyé à <white>" + Text.escape(o.toName()) + "</white> · " + o.kit().colored()
                + (o.kit().stake() ? (o.mise() ? " <gold>avec mise" : " <gray>sans mise") : "")
                + " <gray>· " + rounds(o.rounds()) + " · " + o.map().label() + " <dark_gray>· " + left + " s";
    }

    // ───────────────────────────── Lobby : Cosmétiques ─────────────────────────────

    /** Le cosmétique choisi : essayé sur le personnage, avec le bouton pour l'acheter ou le porter. */
    private Cosmetic picked;
    /** La catégorie montrée : les traînées, ou les tenues (chapeaux, auréole, compagnon). */
    private boolean trailsShown;
    /** La traînée essayée ou portée : ses particules derrière le personnage. */
    private Cosmetic modelTrail;
    /** Le personnage de l'aperçu (vu par lui seul) et les cosmétiques qui le suivent : hors du dessin, gérés ici. */
    private Mannequin model;
    private CosmeticRig modelRig;
    private final List<Cosmetic> modelShows = new ArrayList<>();
    private double modelScale;
    private float modelYaw;
    /** Vers où regarde le personnage au départ (face à l'œil), et où son jeu tourne son corps (voir animateCosmetics). */
    private float modelFacing;
    private float modelBody;
    private int modelSwing;
    private int modelTick;
    /** Lumière (vue par lui seul) pour que le personnage ne soit pas dans le noir du décor. */
    private Location modelLight;
    /** La pièce à côté du solde, qui tourne. */
    private ItemDisplay coin;
    private Transformation coinBase;
    private float coinSpin;

    private static final Color GOLD_FRAME = Color.fromARGB(255, 240, 185, 40);
    private static final double MODEL_X = -0.92;
    private static final double MODEL_FEET = -0.66;
    private static final double MODEL_Z = 0.3;
    private static final double MODEL_H = 0.98;
    /** Zone du personnage : la flèche dessus le fait tourner. */
    private static final double MODEL_HALF = 0.55;

    /** Onglet Cosmétiques : le personnage à gauche, les cosmétiques à droite, le solde au-dessus. */
    private void cosmetics() {
        Cosmetics cos = plugin.cosmetics();
        Cosmetics.Wallet w = cos.walletOf(viewer.getUniqueId(), viewer.getName());
        Map<Cosmetic.Slot, Cosmetic> look = new java.util.EnumMap<>(Cosmetic.Slot.class);
        w.wornAll().forEach(c -> look.put(c.slot, c));
        if (picked != null) {
            look.put(picked.slot, picked);
        }
        preview(look.values());
        hotOver(MODEL_X, MODEL_FEET + MODEL_H / 2, 2 * MODEL_HALF, MODEL_H + 0.2, CLEAR, "<gray>Bouge la flèche sur ton personnage pour le tourner", null);

        double gx = 0.9;
        String balance = "<white>" + SurvivalStats.thousands(w.coins()) + " <gold>XCoins";
        double bw = textWidth(balance, 0.3);
        double left = gx - (bw + 0.22) / 2;
        hotOver(gx, 0.68, bw + 0.34, 0.18, TAB_HOVER, "<gray>Gagne des XCoins en jouant : <white>temps de jeu, connexion du jour, duels, défis du jour, progrès du SMP", null);
        // Devant le cadre : en tournant, la pièce ne rentre pas dedans
        coin = item(left + 0.08, 0.68, 0.13, coinItem(), 0.15);
        coinBase = coin.getTransformation();
        text(left + 0.22 + bw / 2, 0.68, 0.02, balance, 0.3);

        // Les deux catégories
        for (int k = 0; k < 2; k++) {
            boolean trails = k == 1;
            boolean on = trails == trailsShown;
            double cx = gx + (trails ? 0.3 : -0.3);
            hot(cx, 0.44, 0.54, 0.13, on ? DARK : CLEAR, DARK_HOVER, on ? GOLD_FRAME : FRAME,
                    trails ? "<gray>Des particules derrière toi quand tu cours" : "<gray>Chapeaux, auréole et compagnon", () -> {
                        if (trailsShown != trails) {
                            trailsShown = trails;
                            picked = null;
                            pickSound();
                            render();
                        }
                    });
            text(cx, 0.44, 0.02, (on ? "<white><bold>" : "<gray>") + (trails ? "Traînées" : "Tenues"), 0.22);
        }

        List<Cosmetic> all = java.util.Arrays.stream(Cosmetic.values()).filter(c -> c.trail() == trailsShown).toList();
        double[] xs = {gx - 0.31, gx + 0.31};
        double[] ys = {0.1, -0.42};
        double tw = 0.58;
        double th = 0.48;
        for (int i = 0; i < all.size() && i < 4; i++) {
            Cosmetic c = all.get(i);
            double x = xs[i % 2];
            double y = ys[i / 2];
            boolean owned = w.owns(c);
            String tip = "<white>" + c.label + " <dark_gray>· <gray>" + c.slot.label
                    + (owned ? "" : " <dark_gray>· <gold>" + SurvivalStats.thousands(c.price) + " XCoins");
            hot(x, y, tw, th, DARK, DARK_HOVER, c == picked ? GOLD_FRAME : FRAME, tip, () -> {
                picked = c == picked ? null : c;
                pickSound();
                render();
            });
            item(x, y + 0.06, 0.03, c.item(), c.trail() ? 0.2 : 0.26);
            fitText(x, y - 0.13, 0.02, "<white>" + c.label, 0.2, tw - 0.06);
            String status = w.wears(c) ? "<green>✔ Équipé" : owned ? "<gray>Possédé"
                    : (w.coins() >= c.price ? "<gold>" : "<#8a7a50>") + SurvivalStats.thousands(c.price) + " <white>" + Cosmetics.COIN;
            text(x, y - 0.19, 0.02, status, 0.18);
        }

        double ay = -0.8;
        Cosmetic p = picked;
        if (p == null) {
            text(gx, ay, 0.02, "<gray>Choisis un cosmétique pour l'essayer", 0.2);
        } else if (w.wears(p)) {
            button(gx, ay, 0.9, "Retirer", null, () -> {
                cos.wear(viewer, p, false);
                sound(Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.6f, 0.8f);
                render();
            });
        } else if (w.owns(p)) {
            button(gx, ay, 0.9, "Équiper", null, () -> {
                cos.wear(viewer, p, true);
                sound(Sound.ITEM_ARMOR_EQUIP_GOLD, 0.7f, 1.2f);
                render();
            });
        } else if (w.coins() >= p.price) {
            button(gx, ay, 0.9, "Acheter · " + SurvivalStats.thousands(p.price) + " " + Cosmetics.COIN,
                    "<gray>Il te restera <white>" + SurvivalStats.thousands(w.coins() - p.price) + " XCoins", () -> {
                        String error = cos.buy(viewer, p);
                        if (error != null) {
                            sound(Sound.ENTITY_VILLAGER_NO, 0.6f, 1f);
                        } else {
                            sound(Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
                        }
                        render();
                    });
        } else {
            stat(gx, ay, 0.9, "<gray>Il te manque <white>" + SurvivalStats.thousands(p.price - w.coins()) + "</white> XCoins");
        }
    }

    private static ItemStack coinItem() {
        ItemStack stack = new ItemStack(Material.PAPER);
        var meta = stack.getItemMeta();
        meta.setItemModel(new NamespacedKey("xsmp", "xcoin"));
        stack.setItemMeta(meta);
        return stack;
    }

    /** Le personnage de l'aperçu : posé devant le panneau, à gauche, habillé de {@code look}. */
    private void preview(java.util.Collection<Cosmetic> look) {
        modelShows.clear();
        modelShows.addAll(look);
        modelTrail = look.stream().filter(Cosmetic::trail).findFirst().orElse(null);
        modelScale = MODEL_H * blocks(MODEL_Z) / 1.8;
        Location feet = place(MODEL_X, MODEL_FEET, MODEL_Z);
        if (model == null || !model.isValid()) {
            modelYaw = feet.getYaw();
            modelFacing = modelYaw;
            modelBody = modelYaw;
            double scale = modelScale;
            model = feet.getWorld().spawn(feet, Mannequin.class, m -> {
                m.setVisibleByDefault(false);
                m.setPersistent(false);
                m.addScoreboardTag(CosmeticRig.TAG);
                m.setInvulnerable(true);
                m.setSilent(true);
                m.setCollidable(false);
                m.setGravity(false);
                m.setImmovable(true);
                m.setCanPickupItems(false);
                m.setProfile(io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile(viewer.getPlayerProfile()));
                m.setDescription(null);
                m.setCustomNameVisible(false);
                // Sans cape : le personnage se voit mieux
                var parts = m.getSkinParts();
                parts.setCapeEnabled(false);
                m.setSkinParts(parts);
                var attribute = m.getAttribute(org.bukkit.attribute.Attribute.SCALE);
                if (attribute != null) {
                    attribute.setBaseValue(scale);
                }
            });
            viewer.showEntity(plugin, model);
            modelRig = new CosmeticRig(plugin);
            modelRig.viewers(List.of(viewer));
        } else if (model.getLocation().distanceSquared(feet) > 1.0E-4) {
            feet.setYaw(modelYaw);
            model.teleport(feet);
        }
        Cosmetic head = look.stream().filter(Cosmetic::worn).findFirst().orElse(null);
        model.getEquipment().setHelmet(head == null ? null : head.item());
        light(feet);
    }

    private void light(Location feet) {
        Location at = feet.clone().add(0, 1.2 * modelScale, 0);
        at = at.getBlock().getLocation();
        if (at.equals(modelLight) || !at.getBlock().getType().isAir()) {
            return;
        }
        unlight();
        org.bukkit.block.data.BlockData light = Material.LIGHT.createBlockData();
        ((org.bukkit.block.data.Levelled) light).setLevel(13);
        viewer.sendBlockChange(at, light);
        modelLight = at;
    }

    private void unlight() {
        if (modelLight != null && viewer.isOnline()) {
            viewer.sendBlockChange(modelLight, modelLight.getBlock().getBlockData());
        }
        modelLight = null;
    }

    /** Chaque tick : le personnage tourne doucement, ses cosmétiques s'animent ; la pièce tourne. */
    private void animateCosmetics() {
        if (model != null && model.isValid() && modelRig != null) {
            modelTick++;
            double cx = cursorX();
            double cy = cursorY();
            if (Math.abs(cx - MODEL_X) < MODEL_HALF && cy > MODEL_FEET - 0.1 && cy < MODEL_FEET + MODEL_H + 0.1) {
                // La flèche sur le personnage : il se tourne suivant sa position (un demi-tour de chaque côté)
                float target = modelFacing + (float) ((cx - MODEL_X) / MODEL_HALF * 180);
                modelYaw += wrapYaw(target - modelYaw) * 0.3f;
            } else {
                modelYaw += 0.8f;
            }
            model.setRotation(modelYaw, 0);
            model.setBodyYaw(modelYaw);
            if (modelTick % 160 == 80) {
                model.swingMainHand();
                modelSwing = 6;
            }
            // Le jeu du joueur tourne le corps à sa façon : il suit la tête de loin (50° au plus d'écart), et la
            // rattrape pendant un coup de bras. Les ailes suivent le corps tel qu'il le dessine.
            if (modelSwing > 0) {
                modelSwing--;
                modelBody += wrapYaw(modelYaw - modelBody) * 0.3f;
            }
            float gap = wrapYaw(modelYaw - modelBody);
            if (Math.abs(gap) > 50) {
                modelBody += gap - Math.signum(gap) * 50;
            }
            modelRig.update(new CosmeticRig.Pose(model.getLocation(), modelBody, 1.62 * modelScale, false, false, 0.08, modelScale, null), modelShows);
            // La traînée, comme s'il marchait : derrière ses pieds
            Cosmetic t = modelTrail;
            if (t != null && t.particle != null && t.particle.getDataType() == Void.class && modelTick % 3 == 0) {
                java.util.concurrent.ThreadLocalRandom r = java.util.concurrent.ThreadLocalRandom.current();
                double yaw = Math.toRadians(modelBody);
                Location f = model.getLocation();
                double back = 0.3 * modelScale;
                double x = f.getX() + Math.sin(yaw) * back + r.nextDouble(-0.1, 0.1) * modelScale;
                double z = f.getZ() - Math.cos(yaw) * back + r.nextDouble(-0.1, 0.1) * modelScale;
                double y = f.getY() + r.nextDouble(0.05, 0.3) * modelScale;
                double extra = t == Cosmetic.SPARKS ? 0.01 : t == Cosmetic.SOUL ? 0.003 : 0;
                viewer.spawnParticle(t.particle, x, y, z, 1, 0.03, 0.02, 0.03, extra);
            }
        }
        if (coin != null && coin.isValid() && coinBase != null && modelTick % 2 == 0) {
            coinSpin += 0.3f;
            coin.setInterpolationDelay(0);
            coin.setInterpolationDuration(2);
            coin.setTransformation(new Transformation(coinBase.getTranslation(), coinBase.getLeftRotation(), coinBase.getScale(),
                    new Quaternionf(coinBase.getRightRotation()).rotateY(coinSpin)));
        }
    }

    private static float wrapYaw(float degrees) {
        float d = degrees % 360;
        if (d >= 180) {
            d -= 360;
        } else if (d < -180) {
            d += 360;
        }
        return d;
    }

    private void dropPreview() {
        if (model != null) {
            model.remove();
            model = null;
        }
        if (modelRig != null) {
            modelRig.remove();
            modelRig = null;
        }
        unlight();
    }

    @Override
    protected void onClear() {
        dropPreview();
    }

    /** Le compte à rebours du défi envoyé (à 0, le bandeau s'en va), et celui du vote de la map. */
    @Override
    protected void animate() {
        animateCosmetics();
        Match m = voteLine == null ? null : plugin.duels().match(viewer.getUniqueId());
        if (m != null && m.state() == Match.State.VOTING && m.voteSeconds() != voteLeft) {
            voteLeft = m.voteSeconds();
            retext(voteLine, voteText());
        }
        if (challengeLine == null) {
            return;
        }
        Duels.Outgoing o = plugin.duels().outgoing(viewer.getUniqueId());
        long left = o == null ? 0 : Duels.secondsLeft(o.at(), System.currentTimeMillis());
        if (left == 0) {
            render();
        } else if (left != challengeLeft) {
            challengeLeft = left;
            retext(challengeLine, challengeText(o, left));
        }
    }

    /** Les duels en 4 étapes : le kit, les manches, la map, puis classé / non classé / un joueur à défier. Training : le bot à la fin. */
    private void duelWizard(Duels d) {
        UUID me = viewer.getUniqueId();
        Duels.Prefs pr = d.prefs(me);
        double half = (WIDTH - 0.2) / 2;
        panel(-0.11, WIDTH - 0.2, 1.46);
        if (workshop != null) {
            workshop.draw(() -> {
                workshop = null;
                if (d.custom(me).isEmpty()) {
                    duelStep = 1;
                }
                pickSound();
                render();
            }, () -> {
                workshop = null;
                pr.kit = Kit.CUSTOM;
                pr.size = 1;
                duelStep = 2;
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.3f);
                render();
            });
            return;
        }
        button(-half + 0.3, 0.5, 0.44, "◀ Retour", duelStep == 1 ? "<gray>Revenir au choix du mode." : "<gray>Étape précédente.", () -> {
            // Le kit perso va de la map au joueur à défier, sans l'étape « Comment jouer ? »
            duelStep -= duelStep == 5 && pr.kit.custom() ? 2 : 1;
            pickSound();
            render();
        });
        String[] titles = {"", "Choisis ton kit", "Combien de manches ?", "Quelle map ?", training ? "Quelle difficulté ?" : "Comment jouer ?", "Qui défier ?"};
        header(0, 0.5, (training ? "<#8fb8ff>Training</#8fb8ff> <dark_gray>·</dark_gray> " : "") + titles[duelStep]);
        rightText(half - 0.1, 0.5, 0.02, "<gray>Étape <white>" + Math.min(4, duelStep) + "</white>/4", 0.22);
        Duels.Stats st = d.stats(me);
        if (training && duelStep == 1) {
            int done = st.mastered();
            fitText(0, 0.41, 0.02, done == Kit.ranked().size() ? Duels.MASTER_TAG
                    : fr.slipers.xsmp.duel.BotLevel.EXPERT.colored() + " <gray>battu : <white>" + done + "/" + Kit.ranked().size()
                    + "</white> kits <dark_gray>→ " + Duels.MASTER_TAG, 0.19, 3.2);
        }
        switch (duelStep) {
            case 1 -> {
                Kit[] kits = Kit.playable().toArray(new Kit[0]);
                // Au lobby, la tuile « SMP » (son propre stuff du SMP) à droite de la grille
                boolean smp = plugin.isLobby() && !training;
                double step = smp ? 0.58 : 0.68;
                double tw = smp ? 0.52 : 0.6;
                double tx = smp ? 0.48 : 0.54;
                double shift = smp ? -0.29 : 0;
                for (int i = 0; i < kits.length; i++) {
                    Kit k = kits[i];
                    double x = (i % 5 - 2) * step + shift;
                    double y = 0.19 - i / 5 * 0.4;
                    if (k.custom()) {
                        // Deux places (la tuile finit la ligne), une seule si elle est déjà au bout
                        if (i % 5 == 4) {
                            ownTile(d, pr, x, y, tw);
                        } else {
                            ownTile(d, pr, x + step / 2, y, tw + step);
                        }
                        continue;
                    }
                    Duels.KitStats ks = st.peek(k);
                    hot(x, y, tw, KIT_H, DARK, DARK_HOVER, pr.kit == k ? WHITE : FRAME,
                            "<white>" + k.label + " <dark_gray>· " + k.group.label + "\n<gray>" + Text.escape(k.description), () -> {
                                pr.kit = k;
                                if (!k.teams()) {
                                    pr.size = 1;
                                }
                                duelStep = 2;
                                pickSound();
                                render();
                            });
                    item(x, y + 0.075, 0.03, new ItemStack(k.icon), 0.14);
                    fitText(x, y - 0.055, 0.02, "<white>" + k.label, 0.22, tx);
                    fitText(x, y - 0.13, 0.02, training ? beatenLine(st, k) : ks == null ? "<gray>Placement 0/" + Tier.PLACEMENT : Tier.describe(ks.elo, ks.games()), 0.18, tx);
                }
                if (smp) {
                    smpTile(d, pr, 1.46, -0.21);
                }
            }
            case 2 -> {
                fitText(0, 0.32, 0.02, pr.kit.colored() + " <dark_gray>·</dark_gray> <gray>" + pr.kit.group.label, 0.26, 3);
                int[] options = {1, 3, 5};
                for (int i = 0; i < options.length; i++) {
                    int n = options[i];
                    double x = (i - 1) * 1.04;
                    double y = -0.12;
                    hot(x, y, 0.9, 0.62, DARK, DARK_HOVER, pr.rounds == n ? WHITE : FRAME,
                            "<gray>" + (n == 1 ? "Une seule manche : tout se joue d'un coup." : "Le premier à " + (n / 2 + 1) + " manches gagne."), () -> {
                                pr.rounds = n;
                                duelStep = 3;
                                pickSound();
                                render();
                            });
                    text(x, y + 0.08, 0.02, "<white><bold>" + n, 0.8);
                    text(x, y - 0.12, 0.02, "<gray>" + (n == 1 ? "manche" : "manches"), 0.26);
                    fitText(x, y - 0.21, 0.02, "<dark_gray>" + (n == 1 ? "Mort subite" : "Le premier à " + (n / 2 + 1)), 0.19, 0.84);
                }
                if (pr.kit.editable()) {
                    boolean custom = d.hasLayout(me, pr.kit);
                    button(0, -0.68, 1.1, "Ranger ce kit" + (custom ? " <gray>(rangé)" : ""),
                            "<gray>Place les objets de " + pr.kit.label + " où tu veux dans ton inventaire.", () -> bar(d.edit(viewer, pr.kit)));
                } else if (pr.kit.custom()) {
                    button(0, -0.68, 1.1, "✎ Modifier mon kit", "<gray>Ouvrir l'atelier.", () -> openWorkshop(d));
                }
            }
            case 3 -> duelMap(d, pr);
            case 4 -> {
                if (training) {
                    duelBots(d, pr);
                } else {
                    duelMode(d, pr, st);
                }
            }
            default -> duelPlayers(d, pr);
        }
    }

    /** Hauteur d'une tuile de kit : trois rangées entre la ligne des défis et le bas du panneau. */
    private static final double KIT_H = 0.35;

    /** Sous un kit, en Training : le plus fort bot battu avec ce kit. */
    private static String beatenLine(Duels.Stats st, Kit k) {
        if (k.custom()) {
            return "<dark_gray>Hors défis";
        }
        fr.slipers.xsmp.duel.BotLevel b = st.beaten(k);
        return b == null ? "<dark_gray>Aucun bot battu" : b == fr.slipers.xsmp.duel.BotLevel.EXPERT ? "<#8fb8ff>◎ " + b.colored() + " battu" : "<gray>✔ " + b.colored();
    }

    private void openWorkshop(Duels d) {
        workshop = new KitWorkshop(this, d);
        sound(Sound.BLOCK_SMITHING_TABLE_USE, 0.5f, 1.2f);
        render();
    }

    /** La tuile « Kit perso », large : un aperçu de sa barre, ou l'invitation à le composer. */
    private void ownTile(Duels d, Duels.Prefs pr, double x, double y, double w) {
        fr.slipers.xsmp.duel.CustomKit own = d.custom(viewer.getUniqueId());
        boolean empty = own.isEmpty();
        hot(x, y, w, KIT_H, DARK, DARK_HOVER, pr.kit.custom() && !empty ? WHITE : OWN_PURPLE, "<#c79bff>Kit perso</#c79bff> <dark_gray>· "
                + (training ? "le bot a le même" : "sans ELO, pour défier un joueur") + "\n<gray>" + Text.escape(Kit.CUSTOM.description), () -> {
                    if (empty) {
                        openWorkshop(d);
                        return;
                    }
                    pr.kit = Kit.CUSTOM;
                    pr.size = 1;
                    duelStep = 2;
                    pickSound();
                    render();
                });
        fitText(x, y + 0.11, 0.02, "<#c79bff><bold>Kit perso", 0.26, w - 0.1);
        List<ItemStack> bar = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            if (own.get(i) != null) {
                bar.add(own.get(i).stack());
            }
        }
        for (int i = 39; i >= 36 && bar.isEmpty(); i--) {
            if (own.get(i) != null) {
                bar.add(own.get(i).stack());
            }
        }
        if (bar.isEmpty()) {
            item(x, y - 0.01, 0.03, new ItemStack(Kit.CUSTOM.icon), 0.11);
        }
        for (int i = 0; i < bar.size(); i++) {
            item(x + (i - (bar.size() - 1) / 2.0) * 0.105, y - 0.01, 0.03, bar.get(i), 0.085);
        }
        int count = d.customNames(viewer.getUniqueId()).size();
        fitText(x, y - 0.13, 0.02, empty && count == 1 ? "<white>+ Compose ton propre kit"
                : "<gray>" + Text.escape(d.customName(viewer.getUniqueId())) + (count > 1 ? " <dark_gray>· " + count + " kits" : ""), 0.18, w - 0.1);
    }

    /** 3e étape : la map (une précise, une au hasard, ou au vote juste avant le duel). */
    private void duelMap(Duels d, Duels.Prefs pr) {
        pr.map = d.fit(pr.kit, pr.map);
        fitText(0, 0.34, 0.02, pr.kit.colored() + " <dark_gray>·</dark_gray> <gray>" + rounds(pr.rounds), 0.26, 3);
        java.util.function.Consumer<MapPick> choose = pick -> {
            pr.map = pick;
            duelStep = pr.kit.custom() && !training ? 5 : 4;
            pickSound();
            render();
        };
        mapCards(d.maps(pr.kit), -0.05, t -> pr.map.theme() == t, t -> null, t -> "<gray>Jouer sur <white>" + t.label + "</white>.", t -> choose.accept(MapPick.of(t)));
        boolean vote = pr.map.vote() && !training;
        boolean random = !vote && pr.map.theme() == null;
        double side = training ? 0 : -0.62; // seul contre un bot : pas de vote
        hot(side, -0.58, 1.14, 0.2, DARK, DARK_HOVER, random ? WHITE : FRAME,
                "<gray>Une map tirée au sort." + (training ? "" : "\n<gray>En file d'attente : l'adversaire choisit, s'il a une préférence."), () -> choose.accept(MapPick.RANDOM));
        fitText(side, -0.577, 0.02, "<#9edcff><bold>Aléatoire", 0.28, 1.04);
        if (training) {
            return;
        }
        hot(0.62, -0.58, 1.14, 0.2, DARK, DARK_HOVER, vote ? WHITE : FRAME,
                "<gray>Tous les joueurs du duel votent juste avant de commencer.\n<gray>À égalité, la map est tirée au sort parmi les premières.", () -> choose.accept(MapPick.VOTE));
        fitText(0.62, -0.577, 0.02, "<#ff8fb8><bold>Vote", 0.28, 1.04);
    }

    /** Première rangée visible de la liste des maps quand elle défile (-1 : pas encore affichée), et nombre de rangées cachées. */
    private int mapRow = -1;
    private int mapRowsHidden;
    /** Sens du dernier défilement, pour l'animation (0 : aucune). */
    private int mapSlide;
    private static final int MAPS_PER_ROW = 5;
    private static final int MAP_ROWS = 2;

    private void scrollMaps(int direction) {
        int next = Math.max(0, Math.min(mapRowsHidden, mapRow + direction));
        if (next != mapRow) {
            mapSlide = next - mapRow;
            mapRow = next;
            sound(Sound.UI_LOOM_SELECT_PATTERN, 0.35f, 1.5f);
            render();
        }
    }

    /** Beaucoup de maps : deux rangées visibles, qui défilent à la molette (ou avec les flèches et la barre à droite). */
    private void mapList(List<ArenaTheme> maps, double y, java.util.function.Predicate<ArenaTheme> selected,
                         java.util.function.Function<ArenaTheme, String> note, java.util.function.Function<ArenaTheme, String> tip,
                         java.util.function.Consumer<ArenaTheme> action) {
        int rows = (maps.size() + MAPS_PER_ROW - 1) / MAPS_PER_ROW;
        mapRowsHidden = rows - MAP_ROWS;
        if (mapRow < 0) {
            // À l'ouverture : la rangée de la map déjà choisie
            for (int i = 0; i < maps.size(); i++) {
                mapRow = selected.test(maps.get(i)) ? i / MAPS_PER_ROW : mapRow;
            }
        }
        mapRow = Math.max(0, Math.min(mapRowsHidden, mapRow));
        int slide = mapSlide;
        mapSlide = 0;
        double stepX = 0.645;
        double stepY = 0.36;
        double w = stepX - 0.07;
        double h = 0.31;
        for (int i = mapRow * MAPS_PER_ROW; i < Math.min(maps.size(), (mapRow + MAP_ROWS) * MAPS_PER_ROW); i++) {
            ArenaTheme t = maps.get(i);
            int row = i / MAPS_PER_ROW - mapRow;
            double cx = (i % MAPS_PER_ROW - (MAPS_PER_ROW - 1) / 2.0) * stepX - 0.06;
            double cy = y + 0.15 - row * stepY;
            String extra = note.apply(t);
            int first = drawn();
            hot(cx, cy, w, h, DARK, DARK_HOVER, selected.test(t) ? WHITE : FRAME, tip.apply(t), () -> action.accept(t));
            item(cx, cy + 0.06, 0.03, new ItemStack(t.icon()), 0.12);
            fitText(cx, cy - 0.055, 0.02, "<white>" + t.label, 0.25, w - 0.06);
            if (extra != null) {
                fitText(cx, cy - 0.118, 0.02, extra, 0.2, w - 0.06);
            }
            star(t, cx + w / 2 - 0.055, cy + h / 2 - 0.055);
            if (slide != 0) {
                // Les cartes déjà là glissent depuis leur ancienne place ; la nouvelle rangée grandit en arrivant
                boolean entering = row + slide < 0 || row + slide >= MAP_ROWS;
                glideSince(first, cx, cy, entering ? new double[]{cx, cy, 0.05} : new double[]{cx, cy - stepY * slide, 1});
            }
        }
        // Barre de défilement : le curseur montre où l'on est
        double bx = 1.67;
        double track = 0.39;
        double middle = y - 0.03;
        double thumb = track * MAP_ROWS / rows;
        button(bx, y + 0.245, 0.13, 0.12, 0.2, "▲", "<gray>Maps précédentes", () -> scrollMaps(-1));
        button(bx, y - 0.305, 0.13, 0.12, 0.2, "▼", "<gray>Maps suivantes", () -> scrollMaps(1));
        rect(bx, middle, 0.035, track, 0.006, DARK);
        rect(bx, middle + track / 2 - thumb / 2 - (track - thumb) * mapRow / Math.max(1, mapRowsHidden), 0.035, thumb, 0.01, WHITE);
    }

    /** L'ordre des maps à l'écran : les favorites d'abord, figé tant que la liste est affichée (rien ne saute sous la souris). */
    private List<ArenaTheme> mapOrder;
    private boolean mapsShown;

    /** L'étoile d'une carte, dans son coin en haut à droite : met la map en favori, ou l'enlève. */
    private void star(ArenaTheme t, double x, double y) {
        Duels d = plugin.duels();
        UUID me = viewer.getUniqueId();
        boolean on = d.favorite(me, t);
        hotOver(x, y, 0.085, 0.085, STAR_HOVER, on ? "<gray>Enlever <white>" + t.label + "</white> de tes favoris."
                : "<gray>Ajouter <white>" + t.label + "</white> à tes favoris : en premier dans la liste, dès la prochaine fois.", () -> {
            d.toggleFavorite(me, t);
            sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, on ? 0.9f : 1.7f);
            render();
        });
        text(x, y, 0.02, on ? "<#ffd35c>★" : "<dark_gray>☆", 0.22);
    }

    private static final Color STAR_HOVER = Color.fromARGB(255, 84, 84, 92);

    /** Les maps en cartes centrées : une rangée jusqu'à 5, deux jusqu'à 10. */
    private void mapCards(List<ArenaTheme> all, double y, java.util.function.Predicate<ArenaTheme> selected,
                          java.util.function.Function<ArenaTheme, String> note, java.util.function.Function<ArenaTheme, String> tip,
                          java.util.function.Consumer<ArenaTheme> action) {
        if (mapOrder == null || mapOrder.size() != all.size() || !mapOrder.containsAll(all)) {
            mapOrder = plugin.duels().favoritesFirst(viewer.getUniqueId(), all);
        }
        mapsShown = true;
        List<ArenaTheme> maps = mapOrder;
        int n = maps.size();
        if (n > 10) {
            mapList(maps, y, selected, note, tip, action);
            return;
        }
        int rows = n <= 5 ? 1 : 2;
        int per = (n + rows - 1) / rows;
        double step = Math.min(0.8, 3.4 / per);
        double w = step - 0.08;
        double h = rows == 1 ? 0.56 : 0.34;
        for (int i = 0; i < n; i++) {
            ArenaTheme t = maps.get(i);
            int row = i / per;
            int inRow = Math.min(per, n - row * per);
            double cx = (i % per - (inRow - 1) / 2.0) * step;
            double cy = rows == 1 ? y : y + 0.16 - row * 0.4;
            String extra = note.apply(t);
            hot(cx, cy, w, h, DARK, DARK_HOVER, selected.test(t) ? WHITE : FRAME, tip.apply(t), () -> action.accept(t));
            item(cx, cy + (rows == 1 ? 0.1 : 0.06), 0.03, new ItemStack(t.icon()), rows == 1 ? 0.2 : 0.13);
            fitText(cx, cy - (rows == 1 ? 0.1 : 0.06), 0.02, "<white>" + t.label, 0.25, w - 0.06);
            if (extra != null) {
                fitText(cx, cy - (rows == 1 ? 0.2 : 0.13), 0.02, extra, 0.2, w - 0.06);
            }
            star(t, cx + w / 2 - 0.055, cy + h / 2 - 0.055);
        }
    }

    /** Pourquoi la tuile « SMP » est grisée (null : elle ne l'est pas). */
    private String smpBlocked(Duels d) {
        if (!d.smpReachable()) {
            return "Le réseau ne répond pas pour le moment.";
        }
        Boolean has = d.smpStuff(viewer.getUniqueId());
        if (has == null) {
            return "Un instant, on vérifie ton stuff du SMP…";
        }
        return has ? null : "Tu n'as pas encore de stuff sur le SMP";
    }

    /** La tuile « SMP » : un duel avec une copie de son inventaire du SMP (défi seulement, avec ou sans mise). */
    private void smpTile(Duels d, Duels.Prefs pr, double x, double y) {
        String blocked = smpBlocked(d);
        boolean on = blocked == null;
        hot(x, y, 0.54, 1.15, on ? DARK : SMP_OFF, on ? DARK_HOVER : SMP_OFF, pr.kit == Kit.STAKE && on ? WHITE : on ? SMP_GOLD : FRAME,
                on ? "<gold>Ton stuff du SMP</gold>\n<gray>Tu te bats avec une copie de ton inventaire du SMP.\n<gray>Défi seulement, avec ou sans mise."
                        : "<gray>" + blocked, () -> {
                    if (!on) {
                        bar(blocked);
                        return;
                    }
                    pr.kit = Kit.STAKE;
                    pr.size = 1;
                    duelStep = 2;
                    pickSound();
                    render();
                });
        item(x, y + 0.3, 0.03, new ItemStack(on ? Kit.STAKE.icon : org.bukkit.Material.GRAY_DYE), 0.22);
        fitText(x, y + 0.08, 0.02, (on ? "<gold><bold>" : "<dark_gray><bold>") + "SMP", 0.34, 0.5);
        fitText(x, y - 0.04, 0.02, on ? "<white>Ton stuff" : "<dark_gray>Ton stuff", 0.2, 0.5);
        fitText(x, y - 0.12, 0.02, on ? "<gray>du SMP" : "<dark_gray>du SMP", 0.2, 0.5);
        fitText(x, y - 0.28, 0.02, on ? "<dark_gray>Défi seulement" : "<dark_gray>Indisponible", 0.16, 0.5);
        fitText(x, y - 0.36, 0.02, "<dark_gray>" + (on ? "Avec ou sans mise" : ""), 0.16, 0.5);
    }

    /** 4e étape pour le kit « SMP » : avec ou sans mise, puis un joueur du lobby à défier. */
    private void smpMode(Duels d, Duels.Prefs pr) {
        boolean stakes = d.smpStakes();
        if (!stakes) {
            pr.mise = false;
        }
        for (int s = 0; s < 2; s++) {
            boolean mise = s == 1;
            boolean sel = pr.mise == mise;
            boolean off = mise && !stakes;
            double x = mise ? 0.36 : -0.36;
            hot(x, 0.22, 0.66, BH, off ? SMP_OFF : sel ? BTN : DARK, off ? SMP_OFF : sel ? BTN_HOVER : DARK_HOVER, sel ? WHITE : FRAME,
                    off ? "<gray>Les duels avec mise sont désactivés sur le SMP."
                            : mise ? "<gray>Chacun mise des objets de son inventaire du SMP :\n<gray>le gagnant récupère les deux mises au SMP."
                            : "<gray>Chacun se bat avec une copie de son stuff du SMP.\n<gray>Rien n'est perdu.", () -> {
                        if (off) {
                            bar("Les duels avec mise sont désactivés sur le SMP.");
                        } else if (pr.mise != mise) {
                            pr.mise = mise;
                            pickSound();
                            render();
                        }
                    });
            text(x, 0.223, 0.02, (off ? "<dark_gray>" : sel ? "<white>" : "<gray>") + (sel ? "☑ " : "☐ ") + (mise ? "Avec mise" : "Sans mise"), LABEL);
        }
        fitText(0, 0.09, 0.02, pr.mise ? "<gold>Avant le duel, chacun pose sa mise : le gagnant prend tout. Le reste de ton stuff ne risque rien."
                : "<gray>Chacun se bat avec une copie de son stuff du SMP : rien n'est perdu, rien n'est gagné.", 0.19, 3.3);
        int online = d.challengeable(viewer).size();
        modeCard(0, -0.33, "<#ff8fb8><bold>Défier un joueur", new String[]{"<gray>Au lobby ou sur le SMP", "<gray>s'il a du stuff au SMP", "<dark_gray>" + online + " en ligne"},
                "<gray>Choisis qui défier.\n<gray>Pas de file d'attente ni d'ELO avec le stuff du SMP.", () -> {
                    duelStep = 5;
                    duelPage = 0;
                    pickSound();
                    render();
                });
    }

    /** 4e étape : classé, non classé, ou un joueur à défier (et 1 contre 1 / 2 contre 2 pour les kits d'équipe). */
    private void duelMode(Duels d, Duels.Prefs pr, Duels.Stats st) {
        fitText(0, 0.34, 0.02, pr.kit.colored() + " <dark_gray>·</dark_gray> <gray>" + rounds(pr.rounds) + " <dark_gray>·</dark_gray> <gray>" + pr.map.label(), 0.26, 3);
        if (pr.kit.stake()) {
            smpMode(d, pr);
            return;
        }
        if (pr.kit.teams()) {
            for (int s = 1; s <= 2; s++) {
                int size = s;
                boolean on = pr.size == size;
                double x = s == 1 ? -0.3 : 0.3;
                hot(x, 0.2, 0.56, BH, on ? BTN : DARK, on ? BTN_HOVER : DARK_HOVER, on ? WHITE : FRAME,
                        "<gray>File d'attente en " + size + " contre " + size + ".", () -> {
                            if (pr.size != size) {
                                pr.size = size;
                                pickSound();
                                render();
                            }
                        });
                text(x, 0.203, 0.02, (on ? "<white>" : "<gray>") + size + " contre " + size, LABEL);
            }
        } else {
            pr.size = 1;
        }
        Duels.KitStats ks = st.peek(pr.kit);
        int elo = ks == null ? Tier.START : ks.elo;
        int games = ks == null ? 0 : ks.games();
        double cy = -0.25;
        int ranked = d.queueCount(pr.kit, pr.size, true);
        int free = d.queueCount(pr.kit, pr.size, false);
        modeCard(-1.14, cy, "<gold><bold>Classé", new String[]{"<gray>Ton niveau : " + Tier.describe(elo, games), "<gray>" + elo + " ELO en " + pr.kit.label,
                        "<dark_gray>" + ranked + " en file"},
                "<gray>Un adversaire de ton niveau, au hasard.\n<gray>Ton ELO et ton niveau en " + pr.kit.label + " changent.",
                () -> bar(d.joinQueue(viewer, pr.kit, pr.size, true, pr.rounds, pr.map)));
        modeCard(0, cy, "<green><bold>Non classé", new String[]{"<gray>Pour s'entraîner", "<gray>Sans ELO ni niveau en jeu", "<dark_gray>" + free + " en file"},
                "<gray>Un adversaire au hasard, sans enjeu.", () -> bar(d.joinQueue(viewer, pr.kit, pr.size, false, pr.rounds, pr.map)));
        int online = d.challengeable(viewer).size();
        modeCard(1.14, cy, "<#ff8fb8><bold>Défier", new String[]{"<gray>Un joueur du réseau", "<gray>Sans ELO ni niveau en jeu", "<dark_gray>" + online + " en ligne"},
                "<gray>Un ami ou un joueur connecté.", () -> {
                    duelStep = 5;
                    duelPage = 0;
                    pickSound();
                    render();
                });
    }

    private void modeCard(double x, double y, String title, String[] lines, String tip, Runnable action) {
        hot(x, y, 1.0, 0.7, DARK, DARK_HOVER, FRAME, tip, action);
        fitText(x, y + 0.22, 0.02, title, 0.3, 0.92);
        for (int i = 0; i < lines.length; i++) {
            fitText(x, y + 0.04 - i * 0.11, 0.02, lines[i], 0.2, 0.92);
        }
    }

    /** Dernière étape de Training : la difficulté du bot ; le duel part au clic. */
    private void duelBots(Duels d, Duels.Prefs pr) {
        MapPick map = pr.map.vote() ? MapPick.RANDOM : pr.map;
        fitText(0, 0.34, 0.02, pr.kit.colored() + " <dark_gray>·</dark_gray> <gray>" + rounds(pr.rounds)
                + " <dark_gray>·</dark_gray> <gray>" + map.label(), 0.26, 3);
        BotLevel[] levels = BotLevel.values();
        int tiles = levels.length + 1;
        // Cinq tuiles qui tiennent dans le panneau (bord à ±1,77), avec de l'air sur les côtés
        double sp = 0.68;
        double tw = 0.6;
        double th = 0.6;
        double y = -0.12;
        BotLevel best = pr.kit.custom() ? null : d.stats(viewer.getUniqueId()).beaten(pr.kit);
        for (int i = 0; i < levels.length; i++) {
            BotLevel l = levels[i];
            double x = (i - (tiles - 1) / 2.0) * sp;
            boolean beaten = best != null && best.ordinal() >= l.ordinal();
            hot(x, y, tw, th, DARK, DARK_HOVER, pr.bot == l ? WHITE : FRAME,
                    "<gray>Lancer le duel contre le bot " + l.colored() + "<gray>.\n<gray>" + String.join(", ", l.about)
                            + (beaten ? "\n<green>✔ Déjà battu avec ce kit" : "") + "\n<dark_gray>Pas d'ELO, rien dans tes stats.", () -> {
                        pr.bot = l;
                        bar(d.startBot(viewer, pr.kit, pr.rounds, l, map));
                    });
            item(x, y + 0.13, 0.03, new ItemStack(l.icon), 0.18);
            if (beaten) {
                fitText(x + tw / 2 - 0.06, y + th / 2 - 0.06, 0.02, "<green>✔", 0.22, 0.1);
            }
            fitText(x, y - 0.06, 0.02, "<bold>" + l.colored(), 0.28, tw - 0.06);
            fitText(x, y - 0.17, 0.02, "<gray>" + l.about[0], 0.18, tw - 0.06);
        }
        // L'entraînement au combo : un mannequin qui ne se défend pas, une minute
        double dx = (levels.length - (tiles - 1) / 2.0) * sp;
        hot(dx, y, tw, th, DARK, DARK_HOVER, FRAME, "<gray>Une minute contre un mannequin qui ne se défend pas.\n<gray>Enchaîne les coups sans pause : bats ton record.",
                () -> bar(d.startDummy(viewer, pr.kit, map)));
        item(dx, y + 0.13, 0.03, new ItemStack(org.bukkit.Material.ARMOR_STAND), 0.18);
        fitText(dx, y - 0.06, 0.02, "<bold><#ffcf5c>Combo", 0.28, tw - 0.06);
        fitText(dx, y - 0.17, 0.02, "<gray>Record <white>" + d.stats(viewer.getUniqueId()).comboRecord, 0.18, tw - 0.06);
    }

    /** 4e étape, suite : les joueurs à défier (ou dont on peut regarder le duel). */
    private void duelPlayers(Duels d, Duels.Prefs pr) {
        UUID me = viewer.getUniqueId();
        boolean smp = pr.kit.stake();
        fitText(0, 0.34, 0.02, "<gray>Défi : " + pr.kit.colored() + (smp ? (pr.mise ? " <gold>avec mise" : " <gray>sans mise") : "")
                + " <dark_gray>·</dark_gray> <gray>" + rounds(pr.rounds) + " <dark_gray>·</dark_gray> <gray>" + pr.map.label(), 0.24, 3);
        List<UUID> players = d.challengeable(viewer);
        Set<UUID> friends = plugin.friends() == null ? Set.of() : plugin.friends().friendIds(me);
        int per = 10;
        int pages = Math.max(1, (players.size() + per - 1) / per);
        duelPage = Math.min(duelPage, pages - 1);
        double top = 0.18;
        if (players.isEmpty()) {
            fitText(0, 0.02, 0.02, "<gray>Personne d'autre en ligne pour le moment.", 0.24, 3);
            if (!smp) {
                fitText(0, -0.1, 0.02, "<dark_gray>En attendant : Training, contre un bot", 0.2, 3);
            }
        }
        int from = duelPage * per;
        for (int i = 0; i < per && from + i < players.size(); i++) {
            UUID u = players.get(from + i);
            double x = i < 5 ? -0.86 : 0.86;
            double y = top - (i % 5) * 0.14;
            String name = d.nameOf(u);
            String n = Text.escape(name);
            String server = d.serverOf(u);
            rect(x, y, 1.56, BH + 0.02, 0.008, DARK);
            head(x - 0.7, y, 0.02, u, name, 0.08);
            fitText(x - 0.2, y + 0.003, 0.02, (friends.contains(u) ? "<green>" : "<white>") + n
                    + (server != null ? " <dark_gray>·</dark_gray> <#9ecbff>" + Text.escape(server) : ""), 0.21, 0.72);
            if (d.inDuel(u)) {
                button(x + 0.56, y, 0.38, "<aqua>Regarder", "<gray>Regarder le duel de " + n + ".", () -> bar(d.spectate(viewer, u)));
            } else if (smp && server == null && Boolean.FALSE.equals(d.smpStuff(u))) {
                fitText(x + 0.56, y + 0.003, 0.02, "<dark_gray>Pas de stuff", 0.17, 0.4);
            } else {
                button(x + 0.56, y, 0.38, "Défier", "<gray>Défier " + n + " : " + pr.kit.colored()
                        + (smp ? (pr.mise ? " <gold>avec mise" : " <gray>sans mise") : "") + "<gray>, " + rounds(pr.rounds) + "."
                        + (server != null ? "\n<gray>Sa demande arrive dans le chat, sur " + Text.escape(server) + "." : ""), () -> {
                    String err = d.challenge(viewer, name, pr.kit, pr.rounds, pr.mise, pr.map);
                    bar(err);
                    if (err == null) {
                        sound(Sound.ITEM_TRIDENT_RETURN, 0.6f, 1.4f);
                    }
                });
            }
        }
        if (pages > 1) {
            double py = -0.58;
            if (duelPage > 0) {
                button(-0.4, py, 0.24, "◀", null, () -> {
                    duelPage--;
                    render();
                });
            }
            text(0, py, 0.02, "<gray>" + (duelPage + 1) + " / " + pages, 0.22);
            if (duelPage < pages - 1) {
                button(0.4, py, 0.24, "▶", null, () -> {
                    duelPage++;
                    render();
                });
            }
        }
    }

    /** En file d'attente : le temps qui passe, et de quoi la quitter. */
    private void duelQueued(Duels d, Duels.QueueEntry q) {
        panel(-0.11, WIDTH - 0.2, 1.46);
        long s = (System.currentTimeMillis() - q.since()) / 1000;
        text(0, 0.36, 0.02, "<#ff8fb8><bold>⚔ Recherche d'un adversaire", 0.42);
        fitText(0, 0.17, 0.02, q.kit().colored() + " <dark_gray>·</dark_gray> <gray>" + rounds(q.rounds()) + " <dark_gray>·</dark_gray> "
                + (q.ranked() ? "<gold>classé" : "<green>non classé") + " <dark_gray>·</dark_gray> <gray>" + q.size() + " contre " + q.size(), 0.28, 3.2);
        text(0, -0.05, 0.02, "<yellow><bold>" + s / 60 + ":" + String.format("%02d", s % 60), 0.6);
        int waiting = d.queueCount(q.kit(), q.size(), q.ranked());
        fitText(0, -0.28, 0.02, "<gray>" + waiting + (waiting > 1 ? " joueurs" : " joueur") + " en file pour ce kit", 0.22, 3);
        long fill = d.fillIn(viewer.getUniqueId());
        if (fill >= 0) {
            fitText(0, -0.38, 0.02, "<#8fb8ff>Pas de 4e joueur : un bot complète dans " + fill + " s", 0.2, 3);
        }
        button(0, -0.55, 0.9, 0.13, 0.28, "Quitter la file", "<gray>Arrêter de chercher.", () -> {
            d.leaveQueue(viewer);
            pickSound();
        });
    }

    private static Color tileColor(fr.slipers.xsmp.net.Network.ServerEntry s, int i) {
        if (!s.up()) {
            return Color.fromARGB(255, 96, 96, 102);
        }
        if (!s.open()) {
            return Color.fromARGB(255, 230, 140, 50);
        }
        return TILES[i % TILES.length];
    }

    private static Color lighter(Color c) {
        return Color.fromARGB(255, Math.min(255, c.getRed() + 30), Math.min(255, c.getGreen() + 30), Math.min(255, c.getBlue() + 30));
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private String reopen(long at) {
        java.time.ZoneId zone = plugin.access() == null ? java.time.ZoneId.systemDefault() : plugin.access().zone();
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(zone);
        return fr.slipers.xsmp.util.Durations.formatDate(java.time.Instant.ofEpochMilli(at).atZone(zone), now);
    }

    private void christmas() {
        Christmas c = plugin.christmas();
        double col = 1.24;
        fitText(0, 0.58, 0.02, c.countdown(), 0.36, 3.4);

        boolean gifts = plugin.getConfig().getBoolean("christmas.gifts", true);
        String gift1;
        String gift2;
        if (!gifts) {
            gift1 = "<gray>Pas de cadeau cette année";
            gift2 = "";
        } else if (c.receivedToday(viewer)) {
            gift1 = "<green>Reçu aujourd'hui ✔";
            gift2 = "<gray>Le prochain demain";
        } else {
            gift1 = "<gray>Il arrive bientôt";
            gift2 = "<gray>Reste connecté !";
        }
        column(-col, "Cadeau du jour", gift1, gift2);
        column(0, "25 décembre", "<gray>Cadeau deux fois plus gros", "<gray>avec un disque de musique");
        column(col, "Nouvel An", "<gray>Compte à rebours à minuit", "<gray>et feu d'artifice");
        separator(-col / 2, 0.4, -0.02);
        separator(col / 2, 0.4, -0.02);

        boolean snow = plugin.getConfig().getBoolean("christmas.snow", true);
        double bx = snow ? -0.6 : 0;
        button(bx, -0.3, 1.06, "♫ Écouter « Vive le vent »", null, () -> c.jingle(viewer));
        if (snow) {
            TextDisplay[] label = new TextDisplay[1];
            label[0] = button(0.6, -0.3, 1.06, snowLabel(plugin.settings().get(viewer, Setting.SNOW)), null, () -> {
                boolean now = !plugin.settings().get(viewer, Setting.SNOW);
                plugin.settings().set(viewer.getUniqueId(), Setting.SNOW, now);
                retext(label[0], "<white>" + snowLabel(now));
            });
        }
    }

    private static String snowLabel(boolean on) {
        return "Neige : " + (on ? "Oui" : "Non");
    }

    private void column(double x, String title, String line1, String line2) {
        header(x, 0.32, title);
        fitText(x, 0.19, 0.02, line1, 0.22, 1.1);
        if (!line2.isEmpty()) {
            fitText(x, 0.09, 0.02, line2, 0.22, 1.1);
        }
    }

    // ───────────────────────────── Onglet Amis ─────────────────────────────

    private static final int FRIEND_ROWS = 6;

    private void friends() {
        Friends f = plugin.friends();
        double col = 1.16;
        double cw = 1.06;
        List<UUID> list = f.friends(viewer);
        if (friend != null && !list.contains(friend)) {
            friend = null;
            confirmRemove = false;
        }
        if (friend == null && !list.isEmpty()) {
            friend = list.getFirst();
        }
        panel(-0.06, WIDTH - 0.2, 1.56);
        separator(-col / 2, 0.69, -0.47);
        separator(col / 2, 0.69, -0.47);

        // Mes amis (en ligne d'abord)
        header(0, 0.62, "Mes amis (" + list.size() + ")");
        if (list.isEmpty()) {
            fitText(0, 0.4, 0.02, "<gray>Pas encore d'amis.", 0.22, cw);
            fitText(0, 0.3, 0.02, "<gray>← Ajoute-en à gauche", 0.22, cw);
        }
        int pages = Math.max(1, (list.size() + FRIEND_ROWS - 1) / FRIEND_ROWS);
        friendPage = Math.min(friendPage, pages - 1);
        int from = friendPage * FRIEND_ROWS;
        for (int i = 0; i < FRIEND_ROWS && from + i < list.size(); i++) {
            UUID u = list.get(from + i);
            double y = 0.46 - i * 0.13;
            boolean picked = u.equals(friend);
            String name = f.nameOf(u);
            boolean online = f.online(viewer, u) != null || f.elsewhere(u) != null;
            hot(0, y, cw, BH, picked ? BTN : DARK, picked ? BTN_HOVER : DARK_HOVER, FRAME,
                    f.status(viewer, u) + "\n<gray>Clique pour voir ce que tu peux faire avec " + Text.escape(name) + ".", () -> {
                        friend = u;
                        confirmRemove = false;
                        pickSound();
                        render();
                    });
            head(0 - cw / 2 + 0.09, y, 0.02, u, name, 0.07);
            fitText(0 + 0.04, y + 0.003, 0.02, (online ? "<green>● " : "<dark_gray>● ") + "<white>" + Text.escape(name), LABEL, cw - 0.32);
        }
        if (pages > 1) {
            double py = 0.46 - FRIEND_ROWS * 0.13;
            if (friendPage > 0) {
                button(0 - 0.38, py, 0.24, "◀", null, () -> {
                    friendPage--;
                    render();
                });
            }
            text(0, py, 0.02, "<gray>" + (friendPage + 1) + " / " + pages, 0.22);
            if (friendPage < pages - 1) {
                button(0 + 0.38, py, 0.24, "▶", null, () -> {
                    friendPage++;
                    render();
                });
            }
        }

        // L'ami choisi
        if (friend == null) {
            header(col, 0.62, "Ami");
            fitText(col, 0.4, 0.02, "<gray>Ici : boussole, paix, message,", 0.22, cw);
            fitText(col, 0.3, 0.02, "<gray>de l'ami choisi au milieu.", 0.22, cw);
        } else {
            friendActions(f, friend, cw, col);
        }

        // Demandes reçues
        List<UUID> incoming = f.incoming(viewer.getUniqueId());
        header(-col, 0.62, "Demandes" + (incoming.isEmpty() ? "" : " (" + incoming.size() + ")"));
        if (incoming.isEmpty()) {
            fitText(-col, 0.46, 0.02, "<gray>Aucune demande", 0.22, cw);
        }
        for (int i = 0; i < Math.min(3, incoming.size()); i++) {
            UUID u = incoming.get(i);
            String n = Text.escape(f.nameOf(u));
            double y = 0.46 - i * 0.13;
            stat(-col - 0.17, y, 0.7, "<white>" + n);
            button(-col + 0.29, y, 0.15, "<green>✔", "<gray>Accepter " + n, () -> {
                bar(f.accept(viewer, u));
                render();
            });
            button(-col + 0.46, y, 0.15, "<red>✖", "<gray>Refuser " + n, () -> {
                bar(f.deny(viewer, u));
                render();
            });
        }
        if (incoming.size() > 3) {
            text(-col, 0.1, 0.02, "<gray>+ " + (incoming.size() - 3) + " autres : <white>/ami liste", 0.18);
        }

        // Ajouter un ami : par son pseudo (même s'il n'est connecté nulle part), ou parmi ceux qui sont là
        header(-col, -0.01, "Ajouter un ami");
        field(-col, -0.15, cw, "", "Chercher un pseudo…", typingField == Typing.FRIEND, () -> startTyping(Typing.FRIEND, text -> {
            String name = text.trim();
            if (!name.matches("[A-Za-z0-9_]{3,16}")) {
                bar("Pseudo invalide : " + name);
                return;
            }
            viewer.sendActionBar(Text.mm("<gray>Recherche de <white>" + Text.escape(name) + "</white>…"));
            f.requestByName(viewer, name, err -> {
                bar(err);
                if (err == null) {
                    viewer.sendActionBar(Text.mm("<" + Friends.COLOR + ">♥ <gray>Demande envoyée à <white>" + Text.escape(name)
                            + "</white> (il la verra à sa prochaine connexion)"));
                }
                if (plugin.worldMenus().isOpen(viewer)) {
                    render();
                }
            });
        }));
        List<Player> others = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) {
            UUID u = o.getUniqueId();
            if (o != viewer && f.online(viewer, u) != null && !f.areFriends(viewer.getUniqueId(), u) && !incoming.contains(u)) {
                others.add(o);
            }
        }
        others.sort(Comparator.comparing(o -> o.getName().toLowerCase(Locale.ROOT)));
        for (int i = 0; i < Math.min(2, others.size()); i++) {
            Player o = others.get(i);
            UUID u = o.getUniqueId();
            String n = Text.escape(o.getName());
            boolean sent = f.requested(viewer.getUniqueId(), u);
            button(-col, -0.3 - i * 0.13, cw, sent ? "<gray>Demande envoyée à " + n : "+ " + n,
                    sent ? "<gray>Clique pour annuler ta demande." : "<gray>Envoie une demande d'ami à " + n + ".", () -> {
                        if (f.requested(viewer.getUniqueId(), u)) {
                            bar(f.remove(viewer, u));
                        } else {
                            bar(f.request(viewer, o));
                        }
                        render();
                    });
        }


        // Mes réglages sociaux
        List<Friends.Option> options = new ArrayList<>(List.of(Friends.Option.values()));
        if (!plugin.map().enabled()) {
            options.remove(Friends.Option.MAP);
        }
        double[] xs = row(options.size());
        for (int i = 0; i < options.size(); i++) {
            Friends.Option o = options.get(i);
            TextDisplay[] label = new TextDisplay[1];
            label[0] = button(xs[i], -0.66, 1.0, optionLabel(o, f.option(viewer.getUniqueId(), o)), "<gray>" + o.description, () -> {
                boolean now = !f.option(viewer.getUniqueId(), o);
                f.setOption(viewer, o, now);
                retext(label[0], "<white>" + optionLabel(o, now));
            });
        }
    }

    private void friendActions(Friends f, UUID u, double cw, double x) {
        String name = f.nameOf(u);
        String n = Text.escape(name);
        boolean online = f.online(viewer, u) != null;
        header(x, 0.62, n);
        head(x, 0.42, 0.02, u, name, 0.17);
        fitText(x, 0.27, 0.02, f.status(viewer, u), 0.21, cw);

        boolean shown = f.option(u, Friends.Option.LOCATOR);
        fitText(x, 0.12, 0.02, shown ? "<gray>Sur ta barre de localisation : <green>oui" : "<gray>Sur ta barre de localisation : <yellow>il se cache", 0.17, cw);
        TextDisplay[] peace = new TextDisplay[1];
        peace[0] = button(x, -0.01, cw, peaceLabel(f.peace(viewer.getUniqueId(), u)),
                "<gray>Oui : vos coups (épée, flèches, potions) ne se touchent plus.\n<gray>" + n + " est prévenu quand tu changes ce réglage.", () -> {
                    boolean now = f.togglePeace(viewer, u);
                    retext(peace[0], "<white>" + peaceLabel(now));
                });
        double y = -0.14;
        String elsewhere = f.elsewhere(u);
        if (elsewhere != null && !elsewhere.equals(plugin.network().self())) {
            String where = Text.escape(plugin.network().display(elsewhere));
            button(x, y, cw, "Le rejoindre (" + where + ")", "<gray>Aller sur " + where + ", là où est " + n + ".", () -> {
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.2f);
                plugin.network().connect(viewer, elsewhere);
            });
            y -= 0.13;
        }
        if (online || elsewhere != null) {
            button(x, y, cw, "Écrire un message", "<gray>Ferme le menu et prépare le message dans le chat.", () -> {
                plugin.worldMenus().close(viewer);
                Text.send(viewer, "<prefix><click:suggest_command:'/msg " + n + " '><hover:show_text:'<gray>Clique, puis écris ton message'>"
                        + "<#c8a2ff>[Écrire à " + n + "]</#c8a2ff></hover></click>");
            });
            y -= 0.13;
        }
        Duels duels = plugin.duels();
        if ((online || elsewhere != null) && duels != null && viewer.hasPermission("xsmp.duel")) {
            if (plugin.isLobby() && duels.inDuel(u)) {
                button(x, y, cw, "<aqua>Regarder son duel", "<gray>Regarder le duel de " + n + ".", () -> bar(duels.spectate(viewer, u)));
            } else if (plugin.isLobby()) {
                Duels.Prefs pr = duels.prefs(viewer.getUniqueId());
                button(x, y, cw, "Le défier en duel", "<gray>" + pr.kit.colored() + (pr.kit.stake() ? (pr.mise ? " <gold>avec mise" : " <gray>sans mise") : "")
                        + "<gray>, " + (pr.rounds == 1 ? "1 manche" : pr.rounds + " manches") + ", " + duels.fit(pr.kit, pr.map).label()
                        + " (à changer dans Jouer, Duels).", () -> {
                    String err = duels.challenge(viewer, name, pr.kit, pr.rounds, pr.mise, pr.map);
                    bar(err);
                    if (err == null) {
                        show(Tab.PLAY);
                    }
                });
            } else {
                button(x, y, cw, "Le défier en duel", "<gray>Ferme le menu : choisis le kit dans le chat.\n<gray>Le duel a lieu au lobby, puis tu reviens ici.", () -> {
                    plugin.worldMenus().close(viewer);
                    viewer.performCommand("duel " + name);
                });
            }
            y -= 0.13;
        }
        if (!plugin.isLobby()) {
            button(x, y, cw, "Ses statistiques", "<gray>Ferme le menu et affiche ses stats dans le chat.", () -> {
                plugin.worldMenus().close(viewer);
                viewer.performCommand("stats " + name);
            });
            y -= 0.13;
        }
        TextDisplay[] remove = new TextDisplay[1];
        remove[0] = button(x, y, cw, confirmRemove ? "<red>Sûr ? Clique encore" : "Retirer de mes amis",
                "<gray>Vous ne serez plus amis (" + n + " n'est pas prévenu).", () -> {
                    if (!confirmRemove) {
                        confirmRemove = true;
                        retext(remove[0], "<white><red>Sûr ? Clique encore");
                        return;
                    }
                    confirmRemove = false;
                    bar(f.remove(viewer, u));
                    friend = null;
                    render();
                });
    }

    private static String peaceLabel(boolean on) {
        return "Pas de dégâts : " + (on ? "Oui" : "Non");
    }

    private static String optionLabel(Friends.Option o, boolean on) {
        return o.label + " : " + (on ? "Oui" : "Non");
    }

    /** Une erreur (ou rien) dans la barre d'action. */
    void bar(String error) {
        if (error != null) {
            viewer.sendActionBar(Text.mm("<yellow>" + Text.escape(error)));
            sound(Sound.ENTITY_VILLAGER_NO, 0.5f, 1.0f);
        }
    }

    void pickSound() {
        sound(Sound.UI_BUTTON_CLICK, 0.3f, 1.4f);
    }

    // ───────────────────────────── Onglet Duels (lobby) ─────────────────────────────

    boolean showing(Tab t) {
        return tab == t;
    }

    /** Onglet Classement : le kit dont on regarde le classement (null : tous les kits, à la moyenne). */
    private Kit rankKit;
    /** Onglet Classement : à droite, ses derniers duels au lieu du classement. */
    /** Vue de droite de l'onglet : 0 classement, 1 historique, 2 défis du jour, 3 effets de victoire. */
    private int rightView;
    private static final Color DONE = Color.fromARGB(255, 90, 200, 110);

    /** Onglet Classement (lobby) : mes niveaux par kit, à gauche ; le classement d'un kit ou de tous, à droite. */
    private void ranking() {
        Duels d = plugin.duels();
        if (d == null || !d.isLobby()) {
            fitText(0, 0.2, 0.02, "<gray>Les duels sont au lobby.", 0.26, 2);
            return;
        }
        UUID me = viewer.getUniqueId();
        Duels.Stats st = d.stats(me);
        panel(-0.06, WIDTH - 0.2, 1.56);
        separator(0, 0.66, -0.78);

        double lx = -0.88;
        double lw = 1.6;
        header(lx, 0.6, "Mes niveaux");
        Kit[] kits = Kit.ranked().toArray(new Kit[0]);
        double step = Math.min(0.108, 1.08 / kits.length);
        for (int i = 0; i < kits.length; i++) {
            Kit k = kits[i];
            double y = 0.47 - i * step;
            Duels.KitStats ks = st.peek(k);
            boolean on = rankKit == k;
            String tip = (ks == null ? "<gray>Pas encore de duel classé dans ce kit." : "<green>" + ks.wins + " victoire" + (ks.wins > 1 ? "s" : "")
                    + " <dark_gray>·</dark_gray> <red>" + ks.losses + " défaite" + (ks.losses > 1 ? "s" : "")) + "\n<gray>Clique : le classement " + k.label + ".";
            hot(lx, y, lw, step - 0.016, on ? BTN_DARK : DARK, DARK_HOVER, on ? WHITE : FRAME, tip, () -> {
                rankKit = rankKit == k ? null : k;
                rightView = 0;
                pickSound();
                render();
            });
            item(lx - lw / 2 + 0.07, y, 0.03, new ItemStack(k.icon), step * 0.66);
            fitText(lx - 0.42, y + 0.003, 0.02, "<white>" + k.label, 0.2, 0.5);
            fitText(lx + 0.2, y + 0.003, 0.02, ks == null ? "<dark_gray>Placement 0/" + Tier.PLACEMENT : Tier.describe(ks.elo, ks.games()), 0.2, 0.46);
            rightText(lx + lw / 2 - 0.05, y + 0.003, 0.02, ks == null ? "<dark_gray>-" : "<gray>" + ks.elo, 0.2);
        }
        int global = st.globalElo();
        stat(lx, -0.7, lw, global < 0 ? "<gray>Niveau global : <white>termine tes placements"
                : "<gray>Niveau global : " + Tier.of(global).colored() + " <dark_gray>(" + global + ")");

        double rx = 0.88;
        double rw = 1.6;
        header(rx, 0.6, rightView == 1 ? "Mes derniers duels" : rightView == 2 ? "Défis du jour" : rightView == 3 ? "Effets de victoire"
                : rankKit == null ? "Classement" : "Classement " + rankKit.label);
        String[] views = {"Classement", "Historique", "Défis", "Effets"};
        String[] tips = {rankKit == null ? "<gray>Les meilleurs, à la moyenne des kits placés.\n<gray>Clique un kit à gauche pour son classement."
                : "<gray>Revenir au classement de tous les kits.",
                "<gray>Tes " + Duels.Past.KEEP + " derniers duels : adversaire, kit, map, score.",
                "<gray>Trois défis par jour, les mêmes pour tous.\n<gray>Ils débloquent des effets de victoire.",
                "<gray>L'effet joué sur le perdant quand tu le mets à terre."};
        for (int i = 0; i < views.length; i++) {
            int v = i;
            boolean on = rightView == i;
            double bx = rx - 0.6 + i * 0.4;
            hot(bx, 0.47, 0.37, BH, on ? BTN_DARK : DARK, DARK_HOVER, on ? WHITE : FRAME, tips[i], () -> {
                if (v == 0 && rightView == 0) {
                    rankKit = null;
                }
                rightView = v;
                pickSound();
                render();
            });
            fitText(bx, 0.47, 0.02, (on ? "<white>" : "<gray>") + views[i], 0.2, 0.33);
        }
        switch (rightView) {
            case 1 -> history(st, rx, rw);
            case 2 -> dailies(d, st, rx, rw);
            case 3 -> effects(d, st, rx, rw);
            default -> leaderboard(d, me, rx, rw);
        }
        Friends.DuelSetting setting = d.setting(me);
        TextDisplay[] who = new TextDisplay[1];
        who[0] = button(rx, -0.7, 1.5, "Qui peut me défier : " + setting.label,
                "<gray>Tout le monde, seulement mes amis, ou personne.\n<gray>Les joueurs que tu ignores ne peuvent jamais.", () -> {
                    Friends.DuelSetting next = Friends.DuelSetting.values()[(d.setting(me).ordinal() + 1) % Friends.DuelSetting.values().length];
                    d.setSetting(viewer, next);
                    retext(who[0], "<white>Qui peut me défier : " + next.label);
                    pickSound();
                });
    }

    /** Les trois défis du jour et son avancée. */
    private void dailies(Duels d, Duels.Stats st, double rx, double rw) {
        List<fr.slipers.xsmp.duel.Daily.Goal> goals = d.dailyGoals();
        int[] prog = st.daily();
        for (int i = 0; i < goals.size(); i++) {
            fr.slipers.xsmp.duel.Daily.Goal g = goals.get(i);
            int n = Math.min(i < prog.length ? prog[i] : 0, g.target());
            boolean done = n >= g.target();
            double y = 0.29 - i * 0.21;
            hot(rx, y, rw, 0.18, DARK, DARK_HOVER, done ? DONE : FRAME, "<gray>" + g.hint(), null);
            item(rx - rw / 2 + 0.1, y, 0.03, new ItemStack(g.icon()), 0.12);
            fitText(rx + 0.08, y + 0.04, 0.02, (done ? "<green>✔ " : "<white>") + Text.escape(g.label()), 0.2, rw - 0.3);
            int cells = 12;
            int full = n * cells / g.target();
            fitText(rx + 0.08, y - 0.045, 0.02, (done ? "<green>" : "<#ffcf5c>") + "■".repeat(full) + "<dark_gray>" + "■".repeat(cells - full)
                    + " <gray>" + n + "/" + g.target(), 0.18, rw - 0.3);
        }
        fitText(rx, -0.38, 0.02, "<gray>Nouveaux défis dans <white>" + fr.slipers.xsmp.duel.Daily.renewIn()
                + " <dark_gray>·</dark_gray> <gray>Réussis en tout : <white>" + st.dailyDone, 0.18, rw);
    }

    /** Les effets de victoire : celui choisi, ceux débloqués, et comment débloquer les autres. */
    private void effects(Duels d, Duels.Stats st, double rx, double rw) {
        fr.slipers.xsmp.duel.VictoryEffect[] all = fr.slipers.xsmp.duel.VictoryEffect.values();
        fr.slipers.xsmp.duel.VictoryEffect mine = d.effectOf(viewer.getUniqueId());
        double step = 0.125;
        for (int i = 0; i < all.length; i++) {
            fr.slipers.xsmp.duel.VictoryEffect e = all[i];
            boolean open = e.unlocked(st);
            boolean on = e == mine;
            double y = 0.33 - i * step;
            String tip = "<gray>" + e.about + (open ? on ? "\n<green>Ton effet actuel." : "\n<gray>Clique pour le choisir."
                    : "\n<red>Se débloque avec " + e.requirement() + ".");
            hot(rx, y, rw, step - 0.02, on ? BTN_DARK : DARK, DARK_HOVER, on ? WHITE : FRAME, tip, open ? () -> {
                d.chooseEffect(viewer, e);
                pickSound();
                render();
            } : null);
            item(rx - rw / 2 + 0.08, y, 0.03, new ItemStack(e.icon), step * 0.6);
            fitText(rx - 0.3, y + 0.003, 0.02, (open ? "<white>" : "<dark_gray>") + e.label, 0.2, 0.7);
            rightText(rx + rw / 2 - 0.05, y + 0.003, 0.02, on ? "<green>✔ choisi" : open ? "<gray>débloqué" : "<dark_gray>" + e.requirement(), 0.17);
        }
    }

    /** Ses derniers duels, le plus récent en haut ; le détail au survol. */
    private void history(Duels.Stats st, double rx, double rw) {
        List<Duels.Past> past = st.history();
        if (past.isEmpty()) {
            fitText(rx, 0.2, 0.02, "<gray>Pas encore de duel.", 0.21, rw);
            return;
        }
        double step = 0.087;
        for (int i = 0; i < past.size(); i++) {
            Duels.Past h = past.get(i);
            double y = 0.35 - i * step;
            String mode = h.mode() == 0 ? "Classé" : h.mode() == 2 ? (h.bot() == null ? "Avec un bot" : "Bot " + h.bot().colored()) : "Non classé";
            String tip = (h.won() ? "<green>Victoire" : "<red>Défaite") + " <white>" + h.score() + " <gray>contre <white>" + Text.escape(h.opponents())
                    + (h.mates().isEmpty() ? "" : "\n<gray>Avec <white>" + Text.escape(h.mates()))
                    + "\n" + h.kit().colored() + " <dark_gray>·</dark_gray> <gray>" + Text.escape(h.mapLabel()) + " <dark_gray>·</dark_gray> <gray>" + mode
                    + "\n<dark_gray>" + Duels.ago(h.at());
            hot(rx, y, rw, step - 0.014, DARK, DARK_HOVER, FRAME, tip, null);
            fitText(rx - rw / 2 + 0.06, y + 0.003, 0.02, h.won() ? "<green><bold>V" : "<red><bold>D", 0.2, 0.08);
            item(rx - rw / 2 + 0.15, y, 0.03, new ItemStack(h.kit().icon), step * 0.62);
            fitText(rx - 0.33, y + 0.003, 0.02, "<white>" + Text.escape(h.opponents()), 0.19, 0.62);
            fitText(rx + 0.1, y + 0.003, 0.02, "<white>" + h.score(), 0.19, 0.24);
            fitText(rx + 0.38, y + 0.003, 0.02, "<gray>" + Text.escape(h.mapLabel()), 0.17, 0.32);
            String right = h.mode() == 0 ? (h.elo() >= 0 ? "<green>+" : "<red>") + h.elo() : h.mode() == 2 ? "<#8fb8ff>bot" : "<dark_gray>-";
            rightText(rx + rw / 2 - 0.04, y + 0.003, 0.02, right, 0.19);
        }
    }

    /** Le classement d'un kit, ou de tous à la moyenne, et sa place. */
    private void leaderboard(Duels d, UUID me, double rx, double rw) {
        List<Map.Entry<UUID, Duels.Stats>> top = d.top(rankKit, 8);
        if (top.isEmpty()) {
            fitText(rx, 0.2, 0.02, "<gray>Personne n'est encore classé.", 0.21, rw);
        }
        String[] medals = {"<#ffd166>", "<#d9d9d9>", "<#e0a06a>", "<gray>", "<gray>", "<gray>", "<gray>", "<gray>"};
        for (int i = 0; i < top.size(); i++) {
            Map.Entry<UUID, Duels.Stats> e = top.get(i);
            double y = 0.32 - i * 0.1;
            boolean mine = e.getKey().equals(me);
            int elo = Duels.eloOf(e.getValue(), rankKit);
            Duels.KitStats ks = rankKit == null ? null : e.getValue().peek(rankKit);
            fitText(rx - rw / 2 + 0.08, y, 0.02, medals[i] + "#" + (i + 1), 0.2, 0.14);
            head(rx - rw / 2 + 0.2, y, 0.02, e.getKey(), e.getValue().name, 0.065);
            fitText(rx - 0.3, y, 0.02, (mine ? "<yellow>" : "<white>") + Text.escape(e.getValue().name), 0.2, 0.5);
            fitText(rx + 0.3, y, 0.02, ks != null ? Tier.describe(ks.elo, ks.games()) : Tier.of(elo).colored(), 0.19, 0.42);
            rightText(rx + rw / 2 - 0.04, y, 0.02, "<gray>" + elo, 0.2);
        }
        int rank = d.rank(me, rankKit);
        fitText(rx, -0.52, 0.02, rank > 0 ? "<gray>Ta place : <white>#" + rank : "<dark_gray>Tu n'es pas encore dans ce classement", 0.2, rw);
    }

    /** Le duel se prépare : 5 secondes avant le départ vers l'arène. */
    private void duelStarting(Duels d, Match m) {
        UUID me = viewer.getUniqueId();
        int myTeam = m.team(me);
        if (m.state() == Match.State.VOTING) {
            duelVote(d, m);
            return;
        }
        text(0, 0.5, 0.02, "<#ff5c9e><bold>⚔ DUEL", 0.6);
        fitText(0, 0.3, 0.02, m.kit().colored() + " <dark_gray>·</dark_gray> <gray>" + (m.rounds() == 1 ? "1 manche" : m.rounds() + " manches")
                + (m.ranked() ? " <dark_gray>·</dark_gray> <gold>classé" : ""), 0.3, 3);
        fitText(0, 0.12, 0.02, "<white>" + Text.escape(m.teamNames(myTeam)) + " <gray>contre <white>" + Text.escape(m.teamNames(1 - myTeam)), 0.34, 3.2);
        fitText(0, -0.02, 0.02, m.theme() == null ? "<gray>Map : <white>au vote" : "<gray>Map : <white>" + m.theme().label, 0.26, 3);
        if (m.state() == Match.State.COUNTDOWN && m.countdown() <= 0) {
            // La même barre que dans l'arène, où elle continue jusqu'à 100 %
            int part = m.loading();
            text(0, -0.26, 0.02, "<white><bold>Chargement de l'arène", 0.32);
            rect(0, -0.42, 1.62, 0.076, 0.006, PANEL_EDGE);
            rect(0, -0.42, 1.6, 0.056, 0.008, DARK);
            if (part > 0) {
                double w = 1.6 * part / 100;
                rect(-0.8 + w / 2, -0.42, w, 0.056, 0.012, LOADING_PINK);
            }
            text(0, -0.55, 0.02, "<#ff8fb8><bold>" + part + " %", 0.3);
            return;
        }
        String c = m.state() == Match.State.WAITING ? "<gray>En attente des joueurs…" : "<yellow><bold>" + m.countdown();
        text(0, -0.3, 0.02, c, m.state() == Match.State.WAITING ? 0.28 : 0.7);
    }

    /** Vote de la map, juste avant le duel : un clic pour voter, un autre pour changer d'avis. */
    private void duelVote(Duels d, Match m) {
        UUID me = viewer.getUniqueId();
        MapPick mine = m.voted(me);
        text(0, 0.52, 0.02, "<#ff5c9e><bold>Vote pour la map", 0.5);
        int myTeam = m.team(me);
        fitText(0, 0.35, 0.02, m.kit().colored() + " <dark_gray>·</dark_gray> <white>" + Text.escape(m.teamNames(myTeam)) + " <gray>contre <white>"
                + Text.escape(m.teamNames(1 - myTeam)), 0.26, 3.2);
        List<ArenaTheme> maps = m.choices().stream().map(MapPick::theme).filter(java.util.Objects::nonNull).toList();
        mapCards(maps, -0.02, t -> mine != null && mine.theme() == t, t -> voteCount(m.votes(MapPick.of(t))), t -> "<gray>Voter pour <white>" + t.label + "</white>.",
                t -> castVote(d, MapPick.of(t)));
        boolean random = MapPick.RANDOM.equals(mine);
        hot(0, -0.54, 1.5, 0.2, DARK, DARK_HOVER, random ? WHITE : FRAME, "<gray>Voter pour une map tirée au sort.", () -> castVote(d, MapPick.RANDOM));
        String count = voteCount(m.votes(MapPick.RANDOM));
        fitText(0, -0.537, 0.02, "<#9edcff><bold>Aléatoire</bold>" + (count == null ? "" : "  " + count), 0.26, 1.4);
        voteLeft = m.voteSeconds();
        voteLine = text(0, -0.74, 0.02, voteText(), 0.26);
    }

    private static String voteCount(int n) {
        return n == 0 ? null : "<yellow>" + n + (n > 1 ? " votes" : " vote");
    }

    private String voteText() {
        return "<gray>Fin du vote dans <yellow>" + voteLeft + " s";
    }

    private void castVote(Duels d, MapPick pick) {
        pickSound();
        bar(d.vote(viewer, pick));
    }

    /** Fin du duel : victoire ou défaite, ELO, revanche, retour au serveur d'où l'on vient. */
    private void duelResult(Duels d, Duels.Result r) {
        UUID me = viewer.getUniqueId();
        if (r.dummy()) {
            text(0, 0.5, 0.02, "<#ffcf5c><bold>ENTRAÎNEMENT", 0.7);
            int best = r.fight() == null ? 0 : r.fight().combo();
            fitText(0, 0.28, 0.02, r.kit().colored() + " <dark_gray>·</dark_gray> <gray>Meilleur combo <white>" + best + " coups", 0.3, 3.2);
        } else {
            text(0, 0.5, 0.02, r.won() ? "<#7dff8a><bold>VICTOIRE" : "<#ff6b6b><bold>DÉFAITE", 0.7);
            fitText(0, 0.28, 0.02, r.kit().colored() + " <dark_gray>·</dark_gray> <white>" + r.scoreline() + " <gray>contre <white>" + Text.escape(r.opponents()), 0.3, 3.2);
        }
        if (r.dummy()) {
            fitText(0, 0.14, 0.02, "<gray>Ton record : <white>" + r.comboRecord() + " coups <dark_gray>·</dark_gray> <gray>rien ne compte dans tes stats", 0.24, 3);
        } else if (r.ranked()) {
            int delta = r.eloAfter() - r.eloBefore();
            String before = Tier.describe(r.eloBefore(), r.games() - 1);
            String after = Tier.describe(r.eloAfter(), r.games());
            fitText(0, 0.14, 0.02, "<gray>ELO " + r.kit().label + " <white>" + r.eloAfter() + " " + (delta >= 0 ? "<green>+" + delta : "<red>" + delta)
                    + " <dark_gray>·</dark_gray> " + (before.equals(after) ? after : before + " <gray>→ " + after), 0.28, 3.2);
        } else if (r.kit().stake()) {
            fitText(0, 0.14, 0.02, r.won() ? "<gold>Tu remportes la mise (" + Text.escape(r.stake() == null ? "" : r.stake()) + ") : elle t'attend au SMP"
                    : "<red>La mise part chez l'adversaire <dark_gray>·</dark_gray> <gray>ton vrai inventaire n'a pas bougé", 0.24, 3.2);
        } else if (r.bot() != null) {
            fitText(0, 0.14, 0.02, r.botId() != null && r.teams().stream().anyMatch(t -> t.size() > 1)
                    ? "<gray>Avec un bot : rien ne compte dans tes stats" : "<gray>Entraînement : rien ne compte dans tes stats", 0.24, 3);
        } else {
            fitText(0, 0.14, 0.02, "<gray>Non classé : pas d'ELO en jeu", 0.24, 3);
        }
        if (r.fight() != null && !r.dummy()) {
            hot(0, 0.05, 2.3, 0.09, DARK, DARK_HOVER, FRAME, r.fight().details(), null);
            fitText(0, 0.053, 0.02, r.fight().line(), 0.2, 2.2);
        }
        double y = -0.1;
        if (!r.kit().stake()) {
            boolean asked = d.rematchAsked(me);
            boolean offered = d.rematchOffered(me);
            String label = asked ? "<gray>Revanche demandée…" : offered ? "<yellow>Revanche ! (accepter)" : "Revanche";
            button(0, y, 1.1, 0.13, 0.28, label, "<gray>Rejouer le même duel, contre les mêmes joueurs.", () -> {
                if (!asked) {
                    d.askRematch(viewer);
                }
            });
            y -= 0.17;
        }
        String origin = d.origin(me);
        long left = d.returnIn(me);
        if (origin != null && left >= 0) {
            String where = plugin.network() == null ? origin : Text.escape(plugin.network().display(origin));
            fitText(0, y, 0.02, "<gray>Retour sur <white>" + where + "</white> dans <yellow>" + left + "s", 0.24, 3);
            y -= 0.15;
            button(-0.3, y, 0.56, "Rester au lobby", "<gray>Ne pas repartir tout de suite.", () -> d.stay(viewer));
            button(0.3, y, 0.56, "Y aller", "<gray>Retourner sur " + where + " maintenant.", () -> d.returnNow(viewer));
        } else {
            if (origin != null) {
                String where = plugin.network() == null ? origin : Text.escape(plugin.network().display(origin));
                button(-0.3, y, 0.56, "Retour : " + where, "<gray>Retourner sur " + where + ".", () -> d.returnNow(viewer));
                button(0.3, y, 0.56, "Continuer", "<gray>Revenir au menu des duels.", () -> d.dismissResult(viewer));
            } else {
                button(0, y, 1.1, "Continuer", "<gray>Revenir au menu des duels.", () -> d.dismissResult(viewer));
            }
        }
    }

    // ───────────────────────────── Onglet Inventaires ─────────────────────────────

    private static final Color FIELD = Color.fromARGB(255, 12, 12, 12);
    private static final Color FIELD_HOVER = Color.fromARGB(255, 30, 30, 30);

    /** Champ de saisie en cours dans l'onglet Inventaires. */
    private enum Typing { NONE, RENAME, CREATE, FRIEND, KIT }

    private Typing typingField = Typing.NONE;
    private boolean creating;
    private String draftName = "";
    private boolean draftCopy;
    private String fieldError;

    /**
     * Champ de texte : un clic, puis on écrit dans le chat (touche T) et Entrée ; le message ne part pas dans le
     * chat, il arrive dans le champ.
     */
    private void field(double x, double y, double w, String value, String placeholder, boolean active, Runnable onClick) {
        double h = BH + 0.02;
        hot(x, y, w, h, active ? FIELD_HOVER : FIELD, FIELD_HOVER, active ? WHITE : BTN_DARK,
                active ? "<yellow>Appuie sur T, écris, puis Entrée (le message ne part pas dans le chat)." : "<gray>Clique pour écrire.", onClick);
        String shown = active ? "<yellow>✎ Écris dans le chat (touche T)…"
                : value.isEmpty() ? "<dark_gray>" + placeholder : "<white>" + Text.escape(value) + " <dark_gray>✎";
        fitText(x, y + 0.003, 0.02, shown, LABEL, w - 0.06);
    }

    /** Pour l'atelier du kit perso : le champ du nom du kit choisi (Entrée : {@code onText}). */
    void kitField(double x, double y, double w, String value, String placeholder, java.util.function.Consumer<String> onText) {
        field(x, y, w, value, placeholder, typingField == Typing.KIT, () -> startTyping(Typing.KIT, onText));
    }

    /** Commence (ou arrête) la saisie d'un champ. */
    private void startTyping(Typing t, java.util.function.Consumer<String> onText) {
        fieldError = null;
        if (typingField == t) {
            typingField = Typing.NONE;
            plugin.worldMenus().type(viewer, null);
        } else {
            typingField = t;
            plugin.worldMenus().type(viewer, text -> {
                typingField = Typing.NONE;
                onText.accept(text);
                render();
            });
            viewer.sendActionBar(Text.mm("<yellow>Appuie sur T, écris le nom puis Entrée"));
        }
        pickSound();
        render();
    }

    private void stopTyping() {
        typingField = Typing.NONE;
        fieldError = null;
        plugin.worldMenus().type(viewer, null);
    }

    private void inventories() {
        ProfileManager pm = plugin.profiles();
        List<Profile> list = pm.profiles(viewer);
        double col = 1.24;
        double cw = 1.06;
        Profile picked = profileId == null ? null : pm.find(viewer, profileId);
        if (picked == null) {
            picked = pm.active(viewer);
        }
        if (picked == null && !list.isEmpty()) {
            picked = list.getFirst();
        }
        if (creating && list.size() >= pm.max()) {
            creating = false;
        }
        separator(-col / 2, 0.69, -0.47);
        separator(col / 2, 0.69, -0.47);

        // Mes profils
        header(-col, 0.62, "Mes profils (" + list.size() + "/" + pm.max() + ")");
        for (int i = 0; i < Math.min(list.size(), 7); i++) {
            Profile pr = list.get(i);
            double y = 0.46 - i * 0.13;
            boolean sel = !creating && picked != null && pr.id().equals(picked.id());
            boolean active = pm.isActive(viewer, pr);
            hot(-col, y, cw, BH, sel ? BTN : DARK, sel ? BTN_HOVER : DARK_HOVER, FRAME,
                    String.join("\n", ProfilesMenu.details(pr, active)), () -> {
                        profileId = pr.id();
                        creating = false;
                        confirmDelete = false;
                        stopTyping();
                        pickSound();
                        render();
                    });
            glyph(-col - cw / 2 + 0.09, y, 0.02, Icon.of(icon(pr)).component(), 0.07);
            fitText(-col + 0.04, y + 0.003, 0.02, (active ? "<green>● " : "") + "<white>" + Text.escape(pr.name()), LABEL, cw - 0.32);
        }

        if (creating) {
            createForm(pm, cw);
        } else if (picked != null) {
            profileDetails(pm, picked, cw);
            profileActions(pm, picked, col, cw);
        }

        // Réglages généraux
        header(col, -0.08, "Général");
        double y = -0.23;
        if (list.size() < pm.max()) {
            button(col, y, cw, creating ? "Annuler la création" : "+ Nouveau profil",
                    creating ? "<gray>Revenir aux profils." : "<gray>Un profil vide, ou une copie de ton état actuel.", () -> {
                        creating = !creating;
                        stopTyping();
                        if (creating) {
                            draftName = "";
                            draftCopy = false;
                            startTyping(Typing.CREATE, text -> draftName = text);
                        } else {
                            render();
                        }
                    });
            y -= 0.13;
        }
        TextDisplay[] tp = new TextDisplay[1];
        tp[0] = button(col, y, cw, teleportLabel(pm.teleport(viewer)),
                "<gray>En changeant de profil, te téléporter là où tu étais avec lui.\n<gray>Non : tu restes où tu es.", () -> {
                    boolean now = !pm.teleport(viewer);
                    pm.setTeleport(viewer, now);
                    retext(tp[0], "<white>" + teleportLabel(now));
                });
    }

    /** Colonne du milieu : le nom (cliquable pour le changer), l'icône et le contenu du profil choisi. */
    private void profileDetails(ProfileManager pm, Profile pr, double cw) {
        boolean active = pm.isActive(viewer, pr);
        field(0, 0.6, cw, pr.name(), "Nom du profil", typingField == Typing.RENAME, () -> rename(pm, pr));
        if (fieldError != null) {
            fitText(0, 0.49, 0.02, "<red>" + Text.escape(fieldError), 0.19, cw);
        }
        glyph(0, 0.34, 0.02, Icon.of(icon(pr)).component(), 0.18);
        List<String> lines = ProfilesMenu.details(pr, active);
        for (int i = 1; i < lines.size(); i++) {
            fitText(0, 0.16 - (i - 1) * 0.1, 0.02, lines.get(i), 0.21, cw);
        }
    }

    private void rename(ProfileManager pm, Profile pr) {
        startTyping(Typing.RENAME, text -> {
            String error = pm.rename(viewer, pr, text);
            if (error != null) {
                fieldError = error;
                sound(Sound.ENTITY_VILLAGER_NO, 0.5f, 1.0f);
            } else {
                viewer.sendActionBar(Text.mm("<green>Profil renommé en « " + Text.escape(text.strip()) + " »."));
                sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.4f);
            }
        });
    }

    /** Colonne de droite : ce qu'on peut faire du profil choisi. */
    private void profileActions(ProfileManager pm, Profile pr, double col, double cw) {
        boolean active = pm.isActive(viewer, pr);
        header(col, 0.62, "Actions");
        if (!active) {
            button(col, 0.46, cw, "Utiliser ce profil", "<gray>Sauvegarde « " + Text.escape(pm.activeName(viewer)) + " » puis charge « "
                    + Text.escape(pr.name()) + " ».\n<gray>Téléportation à sa position : " + (pm.teleport(viewer) ? "oui" : "non"), () -> {
                plugin.worldMenus().close(viewer);
                // Après la remise en place de fin de menu
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (viewer.isOnline()) {
                        String error = pm.switchTo(viewer, pr);
                        if (error != null) {
                            Text.send(viewer, "<prefix><red>" + Text.escape(error));
                        }
                    }
                }, 3L);
            });
        } else {
            button(col, 0.46, cw, "Sauvegarder maintenant", "<gray>Range ton état actuel dans ce profil (c'est aussi fait\n<gray>automatiquement quand tu changes de profil).", () -> {
                String error = pm.save(viewer);
                if (error != null) {
                    bar(error);
                } else {
                    viewer.sendActionBar(Text.mm("<green>Profil « " + Text.escape(pr.name()) + " » sauvegardé."));
                    sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.4f);
                }
            });
        }
        button(col, 0.33, cw, typingField == Typing.RENAME ? "Annuler le renommage" : "Renommer",
                "<gray>Clique, puis écris le nouveau nom dans le chat (touche T).", () -> rename(pm, pr));
        Material held = viewer.getInventory().getItemInMainHand().getType();
        button(col, 0.2, cw, "Icône : objet en main", held.isAir() ? "<gray>Prends un objet en main : il devient l'icône du profil."
                : "<gray>En main : <white>" + held.getKey().getKey().replace('_', ' '), () -> {
            Material now = viewer.getInventory().getItemInMainHand().getType();
            if (now.isAir()) {
                bar("Prends d'abord un objet en main.");
                return;
            }
            bar(pm.setIcon(viewer, pr, now));
            render();
        });
        if (!active) {
            TextDisplay[] delete = new TextDisplay[1];
            delete[0] = button(col, 0.07, cw, confirmDelete ? "<red>Sûr ? Clique encore" : "<red>Supprimer",
                    "<gray>Supprime ce profil et tout ce qu'il contient\n<gray>(inventaire, coffre de l'Ender, XP) : <red>définitif</red>.", () -> {
                        if (!confirmDelete) {
                            confirmDelete = true;
                            retext(delete[0], "<white><red>Sûr ? Clique encore");
                            return;
                        }
                        confirmDelete = false;
                        bar(pm.delete(viewer, pr));
                        profileId = null;
                        render();
                    });
        }
    }

    /** Colonne du milieu : nouveau profil (nom, copie de l'état actuel). */
    private void createForm(ProfileManager pm, double cw) {
        header(0, 0.62, "Nouveau profil");
        field(0, 0.46, cw, draftName, "Clique ici pour écrire le nom", typingField == Typing.CREATE,
                () -> startTyping(Typing.CREATE, text -> draftName = text));
        if (fieldError != null) {
            fitText(0, 0.35, 0.02, "<red>" + Text.escape(fieldError), 0.19, cw);
        }
        TextDisplay[] copy = new TextDisplay[1];
        copy[0] = button(0, 0.2, cw, copyLabel(draftCopy),
                "<gray>Oui : reprend ton inventaire, ton Ender, ton XP et ta position.\n<gray>Non : un profil vide (vie et faim pleines).", () -> {
                    draftCopy = !draftCopy;
                    retext(copy[0], "<white>" + copyLabel(draftCopy));
                });
        Material held = viewer.getInventory().getItemInMainHand().getType();
        fitText(0, 0.08, 0.02, "<gray>Icône : " + (held.isAir() ? "un coffre <dark_gray>(prends un objet en main pour choisir)"
                : "<white>" + held.getKey().getKey().replace('_', ' ') + " <dark_gray>(en main)"), 0.19, cw);
        button(0, -0.06, cw, "<green>Créer le profil", "<gray>Crée le profil (tu restes sur celui en cours).", () -> {
            if (draftName.isBlank()) {
                fieldError = "Écris d'abord un nom.";
                sound(Sound.ENTITY_VILLAGER_NO, 0.5f, 1.0f);
                render();
                return;
            }
            Material icon = viewer.getInventory().getItemInMainHand().getType();
            String error = pm.create(viewer, draftName, draftCopy, icon.isAir() ? null : icon);
            if (error != null) {
                fieldError = error;
                sound(Sound.ENTITY_VILLAGER_NO, 0.5f, 1.0f);
                render();
                return;
            }
            Profile made = pm.find(viewer, draftName);
            profileId = made == null ? null : made.id();
            creating = false;
            stopTyping();
            viewer.sendActionBar(Text.mm("<green>Profil « " + Text.escape(draftName.strip()) + " » créé."));
            sound(Sound.ENTITY_PLAYER_LEVELUP, 0.4f, 1.6f);
            render();
        });
    }

    private static String copyLabel(boolean on) {
        return "Copier mon état actuel : " + (on ? "Oui" : "Non");
    }

    private static Material icon(Profile pr) {
        Material m = pr.icon();
        return m == null || !m.isItem() || m.isAir() ? Material.CHEST : m;
    }

    private static String teleportLabel(boolean on) {
        return "Téléportation : " + (on ? "Oui" : "Non");
    }

    // ───────────────────────────── Onglet Paramètres ─────────────────────────────

    private void settings() {
        PlayerSettings settings = plugin.settings();
        PlayerSettingsMenu.Group[] groups = PlayerSettingsMenu.Group.values();
        double col = 0.92;
        double bw = 0.82;
        for (int g = 0; g < groups.length; g++) {
            PlayerSettingsMenu.Group group = groups[g];
            double x = (g - (groups.length - 1) / 2.0) * col;
            header(x, 0.62, group.label);
            if (g > 0) {
                separator(x - col / 2, 0.69, -0.12);
            }
            int row = 0;
            for (PlayerSettingsMenu.Option o : PlayerSettingsMenu.OPTIONS) {
                if (o.group() != group || !PlayerSettingsMenu.useful(plugin, o)) {
                    continue;
                }
                double y = 0.46 - row * 0.14;
                TextDisplay[] label = new TextDisplay[1];
                label[0] = button(x, y, bw, toggleLabel(o, settings.get(viewer, o.setting())), String.join("\n", o.description()), () -> {
                    boolean now = !settings.get(viewer, o.setting());
                    settings.set(viewer.getUniqueId(), o.setting(), now);
                    retext(label[0], "<white>" + toggleLabel(o, now));
                });
                row++;
            }
        }

        // Ce que le menu classique avait en plus : carte, profils, ramassage (admins) ; rien de tout ça au lobby
        int slot = 0;
        if (plugin.isLobby()) {
            menuSettings();
            return;
        }
        double[] places = row(countExtras());
        if (plugin.map().enabled() && viewer.hasPermission("xsmp.map")) {
            button(places[slot++], -0.3, 1.0, "Ma carte", "<gray>Ta carte web, avec seulement les zones que tu as explorées\n<gray>(" + plugin.map().exploredChunks(viewer) + " chunks). Le lien arrive dans le chat.", () -> {
                plugin.worldMenus().close(viewer);
                plugin.map().sendLink(viewer, false);
            });
        }
        if (plugin.profiles().allowed(viewer)) {
            button(places[slot++], -0.3, 1.0, "Profils", "<gray>Tes profils d'inventaire et le réglage de téléportation.\n<gray>Profil actif : <white>" + Text.escape(plugin.profiles().activeName(viewer)),
                    () -> show(Tab.INVENTORIES));
        }
        if (viewer.hasPermission(Perms.ADMIN)) {
            TextDisplay[] pickup = new TextDisplay[1];
            pickup[0] = button(places[slot], -0.3, 1.0, pickupLabel(plugin.pickup().enabled(viewer)), "<gray>Réglage admin : quand c'est coupé, tu ne ramasses plus rien au sol.", () -> {
                boolean now = !plugin.pickup().enabled(viewer);
                plugin.pickup().set(viewer, now);
                retext(pickup[0], "<white>" + pickupLabel(now));
            });
        }

        menuSettings();
    }

    /** Réglages du menu lui-même : taille et vitesse de la flèche. */
    private void menuSettings() {
        button(-0.6, -0.55, 1.0, "Taille du menu : " + percent(size()) + " %",
                "<gray>Pour que le menu remplisse ton écran.", this::calibrate);
        List<Double> speeds = WorldMenus.SPEEDS;
        int i = Math.max(0, speeds.indexOf(speed()));
        slider(0.6, -0.55, 1.0, "Vitesse du curseur : " + Math.round(speed() * 100) + " %", (double) i / (speeds.size() - 1),
                "<gray>Clique à gauche pour ralentir la flèche, à droite pour l'accélérer.", direction -> {
                    plugin.worldMenus().stepSpeed(viewer, direction);
                    render();
                });
    }

    private int countExtras() {
        int n = 0;
        if (plugin.map().enabled() && viewer.hasPermission("xsmp.map")) {
            n++;
        }
        if (plugin.profiles().allowed(viewer)) {
            n++;
        }
        if (viewer.hasPermission(Perms.ADMIN)) {
            n++;
        }
        return n;
    }

    /** Positions x de n boutons centrés sur une ligne. */
    private static double[] row(int n) {
        double[] xs = new double[Math.max(n, 1)];
        for (int i = 0; i < n; i++) {
            xs[i] = (i - (n - 1) / 2.0) * 1.15;
        }
        return xs;
    }

    private static String pickupLabel(boolean on) {
        return "Ramassage : " + (on ? "Oui" : "Non");
    }

    private static String toggleLabel(PlayerSettingsMenu.Option o, boolean on) {
        return o.name() + " : " + (on ? "Oui" : "Non");
    }

}
