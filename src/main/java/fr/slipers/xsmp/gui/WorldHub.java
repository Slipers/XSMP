package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.duel.Duels;
import fr.slipers.xsmp.duel.Kit;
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
 * Le menu plein écran : une barre d'onglets en haut, l'onglet choisi dessous, l'aide en bas. Tout est dessiné avec le kit
 * « Holo » (verre sombre, traits lumineux, coins coupés : voir {@link Holo}).
 */
final class WorldHub extends WorldMenu {

    enum Tab {
        PLAY("Jouer", "jouer"),
        DUELS("Classement", "trophee"),
        COSMETICS("Cosmétiques", "chapeau"),
        PROFILE("Profil", "profil"),
        FACTION("Faction", "drapeau"),
        DUNGEONS("Donjons", "donjon"),
        FRIENDS("Amis", "amis"),
        INVENTORIES("Inventaires", "coffre"),
        CHRISTMAS("Noël", "flocon"),
        SETTINGS("Paramètres", "reglages");

        final String label;
        final String icon;

        Tab(String label, String icon) {
            this.label = label;
            this.icon = "i_" + icon;
        }
    }

    private static final Color CLEAR = Color.fromARGB(0, 0, 0, 0);
    /** Verre d'un grand panneau, et son trait. */
    static final Color PANEL = Color.fromRGB(0x0c1224);
    static final Color PANEL_EDGE = Color.fromRGB(0x5f86bd);
    /** Ce qui n'est pas encore là : icône éteinte, trait éteint. */
    static final Color OFF_TINT = Color.fromRGB(0x5a6b8c);
    static final Color LINE = Color.fromRGB(0x35507c);
    /** Trait d'un élément au repos. */
    static final Color FRAME = Color.fromRGB(0x46658f);
    /** Verre d'un bouton (ou d'un choix fait), puis sous la flèche. */
    static final Color BTN = Color.fromRGB(0x263657);
    static final Color BTN_HOVER = Color.fromRGB(0x36507f);
    private static final Color BTN_DARK = Color.fromRGB(0x1f2d4a);
    /** Verre d'une ligne ou d'un choix au repos, puis sous la flèche. */
    static final Color DARK = Color.fromRGB(0x131b30);
    static final Color DARK_HOVER = Color.fromRGB(0x22335a);
    private static final Color SEPARATOR = Color.fromRGB(0x2c4166);
    private static final Color TAB_HOVER = Color.fromRGB(0x22335a);

    private static final double LABEL = 0.225;
    private static final double HEADER = 0.32;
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
    /** Les duels dans Jouer (lobby) : les étapes, la file, le vote, le départ, le résultat. */
    private DuelPage duelPage;

    WorldHub(XSMPPlugin plugin, Player viewer, NamespacedKey tag, Location eye, double room, double size, double speed,
             boolean calibrate, Tab tab) {
        super(plugin, viewer, tag, eye, room, size, speed, calibrate);
        this.tab = tabs().contains(tab) ? tab : tabs().getFirst();
    }

    void show(Tab t) {
        if (tabs().contains(t) && t != tab) {
            stopTyping();
            creating = false;
            doomPage = null;
            recipePage = null;
            dropEmotes();
            sliding = 0; // un nouvel onglet ne finit pas le glissement de l'ancien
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
        if (plugin.dungeons() == null || !plugin.dungeons().enabled()) {
            list.remove(Tab.DUNGEONS);
        }
        if (plugin.factions() == null || !viewer.hasPermission("xsmp.faction")) {
            list.remove(Tab.FACTION);
        }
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
        if (duel().scrolling()) {
            duel().scroll(direction);
            return;
        }
        List<Tab> list = tabs();
        show(list.get(Math.floorMod(list.indexOf(tab) + direction, list.size())));
    }

    @Override
    protected void draw() {
        challengeLine = null;
        coin = null;
        if (tab != Tab.COSMETICS && !(tab == Tab.DUNGEONS && doomPage != null)) {
            dropPreview();
        }
        duel().begin();
        // Pas de voile : le décor (grotte, Nether, End, Deep Dark) reste bien visible derrière le menu
        topBar();
        switch (tab) {
            case PLAY -> play();
            case DUELS -> ranking();
            case COSMETICS -> cosmetics();
            case PROFILE -> {
                if (emotePage != null) {
                    emotePage.draw(() -> {
                        dropEmotes();
                        pickSound();
                        render();
                    });
                } else {
                    profile();
                }
            }
            case DUNGEONS -> {
                if (doomPage != null) {
                    doomPage.draw(() -> {
                        doomPage = null;
                        pickSound();
                        render();
                    });
                } else if (recipePage != null) {
                    recipePage.draw(() -> {
                        recipePage = null;
                        pickSound();
                        render();
                    });
                } else {
                    dungeons().draw(null);
                }
            }
            case FACTION -> faction().draw();
            case FRIENDS -> friends();
            case INVENTORIES -> inventories();
            case CHRISTMAS -> christmas();
            case SETTINGS -> settings();
        }
        duel().end();
        sprite(0, -HEIGHT / 2 + 0.094, 0.001, "pied", WHITE, 1);
        tipLine(0, -0.97, 0.2, duel().scrolling() ? MAPS_HINT : plugin.isLobby() ? LOBBY_HINT : HINT);
    }

    private static final String LOBBY_HINT = "<gray>Molette : changer d'onglet   <dark_gray>·</dark_gray>   <gray>Clic : choisir";
    private static final String MAPS_HINT = "<gray>Molette : voir les autres maps   <dark_gray>·</dark_gray>   <gray>Clic : choisir";
    private static final String HINT = "<gray>Accroupis-toi pour fermer   <dark_gray>·</dark_gray>   <gray>Molette : changer d'onglet";

    // ───────────────────────────── Éléments ─────────────────────────────

    /** Bouton de verre (son trait s'éclaire au survol). Renvoie son texte, pour le changer sans tout redessiner. */
    TextDisplay button(double x, double y, double w, String label, String tip, Runnable action) {
        return button(x, y, w, BH, LABEL, label, tip, action);
    }

    /** Bouton de hauteur {@code h}, texte d'échelle {@code textScale}. */
    TextDisplay button(double x, double y, double w, double h, double textScale, String label, String tip, Runnable action) {
        hot(x, y, w, h, BTN, BTN_HOVER, FRAME, tip, action);
        return fitText(x, y + 0.002, 0.02, Holo.tech("<white>" + label), textScale, w - 0.07);
    }

    /** Bouton principal d'un écran : plein, penché, avec son halo (posé sur le décor, pas sur un panneau). */
    TextDisplay mainButton(double x, double y, double w, Color color, String label, String tip, Runnable action) {
        int first = drawn();
        hotMain(x, y, w, 0.15, color, tip, action);
        TextDisplay t = fitText(x + 0.012, y + 0.002, 0.02, Holo.title("<#0b1020>" + label), 0.34, w - 0.3);
        group(first, 1.05);
        return t;
    }

    /** Bouton carré avec une icône. */
    void iconButton(double x, double y, double size, String icon, String tip, Runnable action) {
        hot(x, y, size, size, BTN, BTN_HOVER, FRAME, tip, action);
        sprite(x, y, 0.02, icon, WHITE, size * 0.6 / (48 / Holo.DENSITY));
    }

    /** Icône du kit, haute de {@code size} unités. */
    TextDisplay icon(double x, double y, String name, Color tint, double size) {
        return sprite(x, y, 0.022, name, tint, size / (48 / Holo.DENSITY));
    }

    /** Le logo en néon, centré en y. */
    private void logo(double y, double k) {
        sprite(0, y, 0.01, "logo", WHITE, k);
    }

    /** Le titre d'un écran, entre deux traits, sous la barre du haut. */
    void pageTitle(double y, String label) {
        double w = textWidth(Holo.title(label), 0.5);
        text(0, y, 0.02, Holo.title("<white>" + label), 0.5);
        sprite(-w / 2 - 0.42, y, 0.02, "titre_g", Holo.PINK, 1);
        sprite(w / 2 + 0.42, y, 0.02, "titre_d", Holo.ICE, 1);
    }

    /** Grand panneau de verre (fond d'un onglet en colonnes). */
    void panel(double y, double w, double h) {
        frame(0, y, w, h, 0.001, PANEL, PANEL_EDGE);
    }

    /** Curseur sombre façon « Sensibilité » : clic à gauche du milieu = moins, à droite = plus. */
    private void slider(double x, double y, double w, String label, double fraction, String tip, IntConsumer step) {
        hot(x, y, w, BH, DARK, DARK_HOVER, FRAME, tip, () -> step.accept(cursorX() < x ? -1 : 1));
        // La jauge remplit le bas de la case, un curseur au bout
        double f = Math.max(0, Math.min(1, fraction));
        double in = w - 0.08;
        rect(x, y - BH / 2 + 0.013, in, 0.008, 0.012, SEPARATOR);
        if (f > 0) {
            rect(x - in / 2 + in * f / 2, y - BH / 2 + 0.013, in * f, 0.008, 0.013, Holo.ICE);
        }
        diamond(x - in / 2 + in * f, y - BH / 2 + 0.013, 0.034, 0.014, WHITE);
        fitText(x, y + 0.009, 0.02, Holo.tech("<white>" + label), LABEL, w - 0.08);
    }

    /** Case sombre non cliquable (une statistique). */
    /** La ligne sous le carrousel, sur un bandeau sombre : lisible devant n'importe quel décor. */
    private void status(String mm) {
        String t = Holo.tech(mm);
        double scale = fit(t, 0.21, 3.2);
        bar(0, -0.613, textWidth(t, scale) + 0.2, 0.085, 0.004, "info", PANEL, null);
        text(0, -0.61, 0.02, t, scale);
    }

    private void stat(double x, double y, double w, String label) {
        bar(x, y, w, BH, 0.008, "info", DARK, Holo.ICE);
        fitText(x, y + 0.003, 0.02, Holo.tech(label), LABEL, w - 0.07);
    }

    /** Une statistique sur une ligne : son icône, son nom à gauche, sa valeur à droite. */
    void statRow(double x, double y, double w, String icon, String label, String value) {
        bar(x, y, w, BH, 0.008, "info", DARK, Holo.ICE);
        icon(x - w / 2 + 0.075, y, icon, Holo.ICE, 0.062);
        double right = textWidth(Holo.tech(value), LABEL);
        rightText(x + w / 2 - 0.045, y + 0.002, 0.02, Holo.tech("<white>" + value), LABEL);
        leftFit(x - w / 2 + 0.135, y + 0.002, 0.02, Holo.tech("<gray>" + label), LABEL * 0.86, w - 0.22 - right);
    }

    private static final Color ON = Color.fromRGB(0x5dffa0);

    /** Réglage oui / non : son nom, et un interrupteur qui bascule au clic ({@code flip} renvoie le nouvel état). */
    void toggle(double x, double y, double w, String name, boolean on, String tip, java.util.function.BooleanSupplier flip) {
        TextDisplay[] mark = new TextDisplay[1];
        hot(x, y, w, BH, DARK, DARK_HOVER, FRAME, tip, () -> {
            boolean now = flip.getAsBoolean();
            sound(Sound.BLOCK_NOTE_BLOCK_BIT, 0.25f, now ? 1.8f : 1.1f);
            retint(mark[0], now ? "inter_on" : "inter_off", now ? ON : OFF_TINT);
        });
        mark[0] = sprite(x + w / 2 - 0.105, y, 0.02, on ? "inter_on" : "inter_off", on ? ON : OFF_TINT, 0.72);
        leftFit(x - w / 2 + 0.05, y + 0.002, 0.02, Holo.tech("<white>" + name), LABEL * 0.9, w - 0.25);
    }

    /** Colonnes de verre côte à côte, du haut au bas donnés. */
    private void columns(double w, double top, double bottom, double... xs) {
        for (double x : xs) {
            frame(x, (top + bottom) / 2, w, top - bottom, 0.001, PANEL, PANEL_EDGE);
        }
    }

    void header(double x, double y, String label) {
        text(x, y, 0.02, Holo.title("<white>" + label), HEADER);
    }

    void separator(double x, double top, double bottom) {
        rect(x, (top + bottom) / 2, 0.006, top - bottom, 0.002, SEPARATOR);
    }

    // ───────────────────────────── Barre du haut ─────────────────────────────

    private static final Color TAB_REST = Color.fromRGB(0x8ea4c8);

    private void topBar() {
        double top = HEIGHT / 2;
        double y = top - 0.095;
        sprite(0, top - 0.125, 0.002, "barre", WHITE, 1);
        sprite(-WIDTH / 2 + 0.24, y + 0.002, 0.02, "logo_petit", WHITE, 1.5);

        double right = WIDTH / 2 - 0.09;
        head(right - 0.065, y, 0.02, viewer, 0.115);
        String me = "<white>" + Text.escape(viewer.getName());
        double nameScale = fit(me, 0.23, 0.42);
        rightText(right - 0.17, y + 0.028, 0.02, me, nameScale);
        String online = Holo.tech("<#5dffa0>● En ligne");
        rightText(right - 0.17, y - 0.036, 0.02, online, 0.17);

        // Les onglets tiennent entre le logo et le pseudo, avec de l'air des deux côtés (centrés si la place le permet)
        double from = -WIDTH / 2 + 0.5;
        double to = right - 0.17 - Math.max(textWidth(me, nameScale), textWidth(online, 0.17)) - 0.1;
        List<Tab> list = tabs();
        double scale = 0.2;
        double gap = 0.1;
        double[] w = new double[list.size()];
        double total;
        while (true) {
            total = gap * (list.size() - 1);
            for (int i = 0; i < list.size(); i++) {
                w[i] = textWidth(Holo.tech(list.get(i).label), scale) + 0.1;
                total += w[i];
            }
            if (total <= to - from || scale <= 0.14) {
                break;
            }
            if (gap > 0.03) {
                gap -= 0.01;
            } else {
                scale -= 0.005;
            }
        }
        double x0 = Math.max(from, Math.min(to - total, -total / 2));
        for (int i = 0; i < list.size(); i++) {
            Tab t = list.get(i);
            double x = x0 + w[i] / 2;
            x0 += w[i] + gap;
            boolean here = t == tab;
            double glow = w[i] / (64 / Holo.DENSITY);
            // La lueur sous l'onglet : là s'il est choisi, sinon seulement sous la flèche
            TextDisplay under = sprite(x, y, 0.006, "onglet", here ? Holo.PINK : Color.BLACK, here ? glow : 0.001, 0.19 / (40 / Holo.DENSITY));
            TextDisplay mark = icon(x, y + 0.034, t.icon, here ? WHITE : TAB_REST, 0.085);
            TextDisplay word = text(x, y - 0.043, 0.02, Holo.tech((here ? "<white>" : "<#8ea4c8>") + t.label), scale);
            hotArea(x, y, w[i], 0.19, on -> {
                if (here) {
                    return;
                }
                retint(mark, t.icon, on ? Holo.ICE : TAB_REST);
                recolor(word, Holo.tech((on ? "<#9edcff>" : "<#8ea4c8>") + t.label));
            }, null, () -> show(t));
        }
    }

    // ───────────────────────────── Onglet Profil ─────────────────────────────

    private void profile() {
        SurvivalStats.Survival s = SurvivalStats.of(plugin, viewer);
        double col = 1.2;
        double sw = 1.0;
        double[] rows = {0.34, 0.2, 0.06, -0.08};
        columns(1.13, 0.7, -0.62, -col, 0, col);

        TextDisplay ring = sprite(-col, 0.29, 0.012, "anneau", Holo.PINK, 0.86);
        spin(ring, -col, 0.29, "anneau", 0.86, 20, 20);
        head(-col, 0.29, 0.02, viewer, 0.27);
        fitText(-col, -0.12, 0.02, Holo.title("<white>" + Text.escape(viewer.getName())), 0.46, 1.0);
        text(-col, -0.24, 0.02, Holo.tech("<gray>" + SurvivalStats.ordinal(s.day()) + " jour sur le SMP"), 0.2);
        if (plugin.emotes() != null && viewer.hasPermission("xsmp.emote")) {
            button(-col, -0.46, 0.92, "Émotes", "<gray>S'asseoir, saluer, applaudir, danser", this::startEmotes);
        } else {
            button(-col, -0.46, 0.92, "Mes paramètres", null, () -> show(Tab.SETTINGS));
        }

        header(0, 0.53, "Activité");
        String km = String.format(Locale.FRANCE, s.kilometers() >= 100 ? "%.0f" : "%.1f", s.kilometers());
        statRow(0, rows[0], sw, "i_horloge", "Temps de jeu", Durations.playtime(s.playSeconds()));
        statRow(0, rows[1], sw, "i_carte", "Distance", km + " km");
        statRow(0, rows[2], sw, "i_pelle", "Blocs minés", SurvivalStats.thousands(s.mined()));
        statRow(0, rows[3], sw, "i_cristal", "Diamants", SurvivalStats.thousands(s.diamonds()));

        header(col, 0.53, "Combat");
        String deaths = s.deaths() + (s.deathRank() > 0 ? " (" + SurvivalStats.ordinal(s.deathRank()) + ")" : "");
        statRow(col, rows[0], sw, "i_duel", "Joueurs tués", SurvivalStats.thousands(s.playerKills()));
        statRow(col, rows[1], sw, "i_epee", "Monstres tués", SurvivalStats.thousands(s.mobKills()));
        statRow(col, rows[2], sw, "i_crane", "Morts", deaths);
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

    /** Repère de la tuile « Training » : les duels contre un bot. */
    private static final Object TRAINING_TILE = new Object();
    private static final Color TRAINING_BLUE = Color.fromARGB(255, 70, 130, 226);

    /** Repère de la tuile « Donjons » : ses étapes se choisissent ici, puis le SMP prend le relais. */
    private static final Object DUNGEON_TILE = new Object();
    private static final Color DUNGEON_VIOLET = Color.fromARGB(255, 132, 84, 214);
    private static final Color SMP_GREEN = Color.fromRGB(0x5df0a0);
    /** Bouton principal qu'on ne peut pas utiliser. */
    private static final Color OFF = Color.fromRGB(0x74819c);
    /** Les étapes d'un donjon (au lobby : ouvertes par-dessus le carrousel). */
    private DungeonWizard wizard;
    private boolean inWizard;

    /** Les mini-jeux, et le choix « Combat » ou « Mini-jeux » de Duels et de Training. */
    private MiniPage miniPage;

    private MiniPage mini() {
        if (miniPage == null) {
            miniPage = new MiniPage(this, plugin, viewer);
        }
        return miniPage;
    }

    private DungeonWizard dungeons() {
        if (wizard == null) {
            wizard = new DungeonWizard(this, plugin, viewer);
        }
        return wizard;
    }

    /** Le choix d'une émote, quand il est ouvert (onglet Profil du SMP). */
    private EmotePage emotePage;
    /** L'onglet Faction (SMP). */
    private FactionPage factionPage;

    private FactionPage faction() {
        if (factionPage == null) {
            factionPage = new FactionPage(this, plugin, viewer);
        }
        return factionPage;
    }

    /** Va à l'onglet Faction, sur cette vue (« Quêtes », « Membres »…). */
    void startFaction(String view) {
        faction().view(view);
        if (tab == Tab.FACTION) {
            render();
        } else {
            show(Tab.FACTION);
        }
    }

    void startEmotes() {
        dropEmotes();
        tab = Tab.PROFILE;
        emotePage = new EmotePage(this, plugin, viewer);
        sound(Sound.BLOCK_NOTE_BLOCK_CHIME, 0.5f, 1.2f);
        render();
    }

    private void dropEmotes() {
        if (emotePage != null) {
            emotePage.clear();
            emotePage = null;
        }
    }

    /** La page de l'armure de Doom, quand elle est ouverte (onglet Donjons du SMP). */
    private DoomPage doomPage;

    /** La page des recettes, quand elle est ouverte (onglet Donjons du SMP). */
    private RecipePage recipePage;

    void startRecipes() {
        tab = Tab.DUNGEONS;
        recipePage = new RecipePage(this, plugin, viewer);
        sound(Sound.BLOCK_SMITHING_TABLE_USE, 0.4f, 1.2f);
        render();
    }

    void startDoom() {
        tab = Tab.DUNGEONS;
        recipePage = null;
        doomPage = new DoomPage(this, plugin, viewer);
        sound(Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.5f, 0.7f);
        render();
    }

    /** Ouvre les étapes d'un donjon dans Jouer (lobby). */
    void startDungeon() {
        tab = Tab.PLAY;
        inWizard = true;
        wizard = null;
        render();
    }

    /** Le SMP d'ici (réseau) : là où sont les donjons. */
    private fr.slipers.xsmp.net.Network.ServerEntry smpServer() {
        fr.slipers.xsmp.net.Network net = plugin.network();
        return net == null || !net.active() ? null : net.servers().stream().filter(s -> !s.lobby()).findFirst().orElse(null);
    }

    private DuelPage duel() {
        if (duelPage == null) {
            duelPage = new DuelPage(this, plugin, viewer);
        }
        return duelPage;
    }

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
        if (inWizard && !(d != null && mini().busy()) && (d == null || d.match(viewer.getUniqueId()) == null && d.queued(viewer.getUniqueId()) == null)) {
            dungeons().draw(() -> {
                inWizard = false;
                pickSound();
                render();
            });
            return;
        }
        if (d == null) {
            carousel(null, false);
            return;
        }
        UUID me = viewer.getUniqueId();
        Match m = d.match(me);
        if (m != null && (m.state() == Match.State.WAITING || m.state() == Match.State.VOTING || m.state() == Match.State.COUNTDOWN)) {
            duel().starting(d, m);
            return;
        }
        Duels.Result r = d.result(me);
        if (r != null) {
            duel().result(d, r);
            return;
        }
        if (mini().active()) {
            mini().draw(() -> {
                duel().open(mini().training());
                render();
            }, () -> {
                duel().close();
                render();
            });
            return;
        }
        boolean banner = duelBanner(d);
        Duels.QueueEntry q = d.queued(me);
        if (q != null) {
            duel().queued(d, q, banner);
        } else if (duel().active()) {
            duel().draw(d, banner, () -> {
                boolean bots = duel().training();
                duel().close();
                if (mini().available()) {
                    mini().openModes(bots); // sinon, pas de mini-jeux ici : retour au carrousel
                }
                pickSound();
                render();
            });
        } else {
            carousel(d, banner);
        }
    }

    /** Ouvre le choix du mini-jeu dans Jouer (lobby). */
    void startMini() {
        inWizard = false;
        duel().close();
        if (duelsHere() && mini().available()) {
            mini().openGames(false);
        }
        if (tab == Tab.PLAY) {
            render();
        } else {
            show(Tab.PLAY);
        }
    }

    /** Duels ou Training : d'abord « Combat » ou « Mini-jeux » (ou droit aux combats, sans mini-jeux ici). */
    private void chooseMode(boolean bots) {
        if (mini().available()) {
            duel().close();
            mini().openModes(bots);
        } else {
            duel().open(bots);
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
        if (smpServer() != null) {
            list.add(Math.min(d != null ? 3 : 1, list.size()), DUNGEON_TILE);
        }
        logo(banner ? 0.52 : 0.56, banner ? 1.1 : 1.5);
        if (list.isEmpty()) {
            fitText(0, 0.05, 0.02, "<gray>Aucun serveur à rejoindre pour le moment.", 0.28, 3.4);
            fitText(0, -0.1, 0.02, "<dark_gray>Le lobby attend d'être relié au proxy (voir le guide d'installation).", 0.2, 3.4);
            return;
        }
        serverIndex = Math.max(0, Math.min(serverIndex, list.size() - 1));
        double ty = -0.02;
        // Juste après un clic : chaque tuile glisse de son ancienne place à la nouvelle. Si le glissement d'avant n'est
        // pas fini (clics rapides, menu redessiné en route), elle repart d'où elle en est, sans sauter en arrière.
        int now = Bukkit.getCurrentTick();
        double shift = (slideFrom < 0 ? 0 : serverIndex - slideFrom) + sliding * (1 - glided(now - slidAt));
        slideFrom = -1;
        if (Math.abs(shift) < 0.02) {
            shift = 0;
        }
        sliding = shift;
        slidAt = now;
        for (int i = 0; i < list.size(); i++) {
            int off = i - serverIndex;
            double before = off + shift;
            if (Math.abs(off) > 2 && Math.abs(before) >= 3) {
                continue;
            }
            boolean leaving = Math.abs(off) > 2; // elle sort : encore là le temps de disparaître
            int at = leaving ? (off > 0 ? 2 : -2) : off;
            Object o = list.get(i);
            boolean picked = at == 0;
            double x = tileX(at);
            double diag = tileDiagonal(at);
            Color c;
            String icon;
            String name;
            String count;
            if (o == DUELS_TILE) {
                c = DUEL_PINK;
                icon = "i_duel";
                name = "Duels";
                int n = d.playing() + (plugin.miniGames() == null ? 0 : plugin.miniGames().count(false));
                count = n + " EN JEU";
            } else if (o == TRAINING_TILE) {
                c = TRAINING_BLUE;
                icon = "i_cible";
                name = "Training";
                count = d.training() + (plugin.miniGames() == null ? 0 : plugin.miniGames().count(true)) + " EN TRAINING";
            } else if (o == DUNGEON_TILE) {
                c = DUNGEON_VIOLET;
                icon = "i_donjon";
                name = "Donjons";
                count = "SEUL OU À PLUSIEURS";
            } else {
                fr.slipers.xsmp.net.Network.ServerEntry s = (fr.slipers.xsmp.net.Network.ServerEntry) o;
                c = tileColor(s, i);
                icon = s.lobby() ? "i_maison" : "i_monde";
                name = s.display();
                count = s.online() + (s.online() > 1 ? " JOUEURS" : " JOUEUR");
            }
            String n = Text.escape(name);
            int tile = i;
            TextDisplay plate;
            if (leaving) {
                plate = plate(x, ty, diag, c, lighter(c), false, null, null);
            } else {
                plate = plate(x, ty, diag, c, lighter(c), picked,
                        picked ? (o == DUELS_TILE ? "<gray>Clique sur <white>Jouer</white> pour choisir ton duel."
                                : o == TRAINING_TILE ? "<gray>Clique sur <white>S'entraîner</white> pour choisir ton bot."
                                : o == DUNGEON_TILE ? "<gray>Clique sur <white>Explorer</white> pour choisir ton donjon." : "<gray>Clique sur <white>Rejoindre</white> pour y aller.")
                                : "<gray>Clique pour choisir <white>" + n + "</white>.", () -> choose(tile));
            }
            TextDisplay image = sprite(x, ty, 0.03, icon, picked ? WHITE : lighter(c), diag * 0.42 / (48 / Holo.DENSITY));
            String label = Holo.title("<" + hex(lighter(c)) + ">" + n);
            TextDisplay title = fitText(x, NAME_Y, 0.02, label, tileName(at), NAME_WIDTH);
            TextDisplay below = fitText(x, NAME_Y - 0.085, 0.02, Holo.tech("<gray>" + count), 0.18, NAME_WIDTH);
            if (shift != 0) {
                double size = tileDiagonal(before) / diag;
                double then = tileDiagonal(off) / diag;
                glide(plate, x, ty, 0.008, new double[]{tileX(before), ty, size}, new double[]{tileX(off), ty, then});
                glide(image, x, ty, 0.03, new double[]{tileX(before), ty, size}, new double[]{tileX(off), ty, then});
                // Le nom garde sa vraie taille d'un bout à l'autre (sinon il change d'un coup au départ du glissement)
                double named = fit(label, tileName(at), NAME_WIDTH);
                glide(title, x, NAME_Y, 0.02, new double[]{tileX(before), NAME_Y, fit(label, tileName(before), NAME_WIDTH) / named},
                        new double[]{tileX(off), NAME_Y, fit(label, tileName(off), NAME_WIDTH) / named});
                double by = NAME_Y - 0.085;
                glide(below, x, by, 0.02, new double[]{tileX(before), by, tileShown(before)}, new double[]{tileX(off), by, tileShown(off)});
            }
        }
        // Pas de flèche qui ne mène nulle part, au bout de la liste
        if (serverIndex > 0) {
            iconButton(-1.68, ty, 0.17, "i_gauche", "<gray>Précédent", () -> choose(serverIndex - 1));
        }
        if (serverIndex < list.size() - 1) {
            iconButton(1.68, ty, 0.17, "i_droite", "<gray>Suivant", () -> choose(serverIndex + 1));
        }

        Object picked = list.get(serverIndex);
        if (picked == DUELS_TILE) {
            int queued = d.queueSize();
            status("<#ff8fb8>" + d.playing() + " en duel <dark_gray>·</dark_gray> <gray>" + queued + " en file d'attente");
            mainButton(0, -0.75, 0.8, Holo.PINK, "Jouer", "<gray>Combat ou mini-jeux, contre d'autres joueurs.", () -> {
                chooseMode(false);
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.3f);
                render();
            });
            return;
        }
        if (picked == TRAINING_TILE) {
            status("<#8fb8ff>Combat ou mini-jeux <dark_gray>·</dark_gray> <gray>4 difficultés, rien ne compte dans tes stats");
            mainButton(0, -0.75, 0.8, lighter(TRAINING_BLUE), "S'entraîner", "<gray>Combat ou mini-jeux, contre des bots.", () -> {
                chooseMode(true);
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.3f);
                render();
            });
            return;
        }
        if (picked == DUNGEON_TILE) {
            status("<#c79bff>Des manches, un boss, un trésor <dark_gray>·</dark_gray> <gray>3 lieux sur le SMP");
            fr.slipers.xsmp.apply.ApplicationManager.Gate no = plugin.applications() == null ? null : plugin.applications().gate(viewer);
            mainButton(0, -0.75, 0.8, no != null ? OFF : lighter(DUNGEON_VIOLET), "Explorer", no != null ? "<gray>Il faut d'abord être accepté sur le SMP."
                    : "<gray>Choisis le lieu, les manches, la difficulté,\n<gray>ton équipement, puis avec qui.", () -> {
                if (no != null) {
                    bar("Il faut d'abord être accepté sur le SMP.");
                    return;
                }
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.3f);
                startDungeon();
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
        status(state);
        String tip = !s.up() ? "<gray>Ce serveur ne répond pas pour le moment." : s.open() ? "<gray>Aller sur " + Text.escape(s.display()) + "."
                : "<gray>Fermé au public : seuls les joueurs autorisés peuvent entrer.";
        // Le SMP est sur candidature : on candidate d'ici (le SMP garde les dossiers)
        fr.slipers.xsmp.apply.ApplicationManager.Gate gate = !s.lobby() && plugin.applications() != null ? plugin.applications().gate(viewer) : null;
        if (gate != null) {
            mainButton(0, -0.75, 1.0, gate.action() == null ? OFF : SMP_GREEN, gate.label(), gate.tip(), () -> {
                if (gate.action() != null) {
                    sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.2f);
                    gate.action().run();
                }
            });
            return;
        }
        mainButton(0, -0.75, 0.8, s.up() ? SMP_GREEN : OFF, s.up() ? "Rejoindre" : "Indisponible", tip, () -> {
            if (s.up()) {
                sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.2f);
                net.connect(viewer, s.name());
            }
        });
    }

    /** Hauteur des noms sous les tuiles. */
    private static final double NAME_Y = -0.43;

    /** Largeur maximum du nom et de la ligne sous une tuile. */
    private static final double NAME_WIDTH = 0.62;

    /** La tuile choisie avant le dernier clic, pour l'animation (-1 : pas d'animation). */
    private int slideFrom = -1;
    /** Le dernier glissement du carrousel : de combien de rangs (une fraction s'il en interrompait un autre), et quand. */
    private double sliding;
    private int slidAt;

    private void choose(int i) {
        if (i != serverIndex) {
            slideFrom = serverIndex;
            serverIndex = i;
            sound(Sound.ENTITY_BREEZE_SLIDE, 0.12f, 1.8f);
            pickSound();
            render();
        }
    }

    /** Selon le rang depuis le centre (0, 1, 2, puis caché au bord) : place, diagonale et taille du nom d'une tuile. */
    private static final double[] TILE_X = {0, 0.72, 1.3, 1.56};
    private static final double[] TILE_DIAGONAL = {0.6, 0.42, 0.42, 0.001};
    private static final double[] TILE_NAME = {0.42, 0.3, 0.3, 0.001};

    /** Valeur à ce rang, même entre deux places (une tuile en plein glissement). */
    private static double atRank(double[] values, double rank) {
        double a = Math.min(Math.abs(rank), values.length - 1);
        int i = (int) Math.floor(a);
        return i + 1 < values.length ? values[i] + (values[i + 1] - values[i]) * (a - i) : values[i];
    }

    private static double tileX(double rank) {
        return Math.signum(rank) * atRank(TILE_X, rank);
    }

    private static double tileDiagonal(double rank) {
        return atRank(TILE_DIAGONAL, rank);
    }

    private static double tileName(double rank) {
        return atRank(TILE_NAME, rank);
    }

    /** La ligne sous la tuile garde sa taille, sauf en sortant du carrousel. */
    private static double tileShown(double rank) {
        return Math.min(1, atRank(TILE_NAME, rank) / TILE_NAME[1]);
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
        bar(0, y, w, 0.13, 0.006, "sel", DARK, Holo.PINK);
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
    /** Le rayon montré. */
    private Shelf shelf = Shelf.WEAR;
    /** La traînée essayée ou portée : ses particules derrière le personnage. */
    private Cosmetic modelTrail;
    /** Le personnage de l'aperçu (vu par lui seul) et les cosmétiques qui le suivent : hors du dessin, gérés ici. */
    private Mannequin model;
    private CosmeticRig modelRig;
    private final List<Cosmetic> modelShows = new ArrayList<>();
    private double modelScale;
    private double modelX = MODEL_X;
    private double modelFeet = MODEL_FEET;
    private double modelH = MODEL_H;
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

    private static final double MODEL_X = -0.92;
    private static final double MODEL_FEET = -0.6;
    private static final double MODEL_Z = 0.3;
    private static final double MODEL_H = 0.98;
    /** Zone du personnage : la flèche dessus le fait tourner. */
    private static final double MODEL_HALF = 0.55;

    /** Les rayons de la boutique. */
    private enum Shelf {
        WEAR("Tenues", "i_chapeau", "<gray>Chapeau, couronne et auréole"),
        PETS("Compagnons", "i_patte", "<gray>Ils te suivent partout. <white>Accroupis-toi en les regardant</white> pour les caresser"),
        TRAILS("Traînées", "i_etincelles", "<gray>Des particules derrière toi quand tu cours");

        final String label;
        final String icon;
        final String tip;

        Shelf(String label, String icon, String tip) {
            this.label = label;
            this.icon = icon;
            this.tip = tip;
        }

        static Shelf of(Cosmetic c) {
            return c.trail() ? TRAILS : c.slot == Cosmetic.Slot.PET ? PETS : WEAR;
        }

        List<Cosmetic> stock() {
            return java.util.Arrays.stream(Cosmetic.values()).filter(c -> of(c) == this).toList();
        }
    }

    private static final Color GOLD = Color.fromRGB(0xffc247);

    /** Onglet Cosmétiques : le personnage sur son socle à gauche, la boutique à droite, le solde au-dessus. */
    private void cosmetics() {
        Cosmetics cos = plugin.cosmetics();
        Cosmetics.Wallet w = cos.walletOf(viewer.getUniqueId(), viewer.getName());
        Map<Cosmetic.Slot, Cosmetic> look = new java.util.EnumMap<>(Cosmetic.Slot.class);
        w.wornAll().forEach(c -> look.put(c.slot, c));
        if (picked != null) {
            look.put(picked.slot, picked);
        }
        modelX = MODEL_X;
        modelFeet = MODEL_FEET;
        modelH = MODEL_H;
        petX = MODEL_X + 0.52;
        // Le socle : deux anneaux couchés sous ses pieds
        sprite(MODEL_X + 0.12, MODEL_FEET - 0.01, 0.002, "anneau", Holo.PINK, 1.75, 0.42);
        sprite(MODEL_X + 0.12, MODEL_FEET - 0.01, 0.003, "anneau_fin", Holo.ICE, 1.7, 0.4);
        preview(look.values());
        Cosmetic head = look.values().stream().filter(Cosmetic::worn).findFirst().orElse(null);
        wear(head == null ? null : head.item(), null, null, null);
        hotOver(MODEL_X - 0.1, MODEL_FEET + MODEL_H / 2, 2 * MODEL_HALF - 0.4, MODEL_H + 0.2, CLEAR, "<gray>Bouge la flèche sur ton personnage pour le tourner", null);
        if (petKind != null) {
            hotOver(petX + 0.04, petY() + 0.2, 0.42, 0.5, CLEAR, "<gray>Clique : une caresse", () -> {
                petAct = modelTick;
                sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.3f, 1.8f);
            });
        }

        double gx = 0.8;
        double pw = 1.74;
        frame(gx, -0.01, pw, 1.28, 0.001, PANEL, PANEL_EDGE);
        String balance = Holo.title("<white>" + SurvivalStats.thousands(w.coins()));
        double bw = textWidth(balance, 0.3) + 0.27;
        double bx = gx + pw / 2 - bw / 2;
        hot(bx, 0.735, bw, 0.14, DARK, DARK_HOVER, GOLD, "<gold>XCoins <dark_gray>· <gray>Se gagnent en jouant : <white>temps de jeu, connexion du jour, duels, défis, progrès du SMP", null);
        coin = item(bx - bw / 2 + 0.1, 0.735, 0.13, coinItem(), 0.12);
        coinBase = coin.getTransformation();
        text(bx + 0.06, 0.737, 0.02, balance, 0.3);

        // Les rayons
        Shelf[] shelves = Shelf.values();
        double cw = (pw - 0.1 - 0.04 * (shelves.length - 1)) / shelves.length;
        for (int k = 0; k < shelves.length; k++) {
            Shelf s = shelves[k];
            boolean on = s == shelf;
            double cx = gx - pw / 2 + 0.05 + cw / 2 + k * (cw + 0.04);
            hot(cx, 0.51, cw, 0.14, DARK, DARK_HOVER, on ? WHITE : FRAME, s.tip, () -> {
                if (shelf != s) {
                    shelf = s;
                    picked = null;
                    pickSound();
                    render();
                }
            });
            String name = Holo.tech((on ? "<white>" : "<#8ea4c8>") + s.label);
            double nw = Math.min(textWidth(name, 0.22), cw - 0.18);
            icon(cx - nw / 2 - 0.02, 0.51, s.icon, on ? WHITE : Holo.ICE, 0.075);
            fitText(cx + 0.05, 0.512, 0.02, name, 0.22, cw - 0.18);
        }

        // Les cartes : grandes quand il y en a peu
        List<Cosmetic> all = shelf.stock();
        int cols = all.size() == 4 ? 2 : Math.min(3, all.size());
        int rows = (all.size() + cols - 1) / cols;
        double tw = (pw - 0.1 - 0.04 * (cols - 1)) / cols;
        double th = (0.98 - 0.04 * (rows - 1)) / rows;
        for (int i = 0; i < all.size(); i++) {
            Cosmetic c = all.get(i);
            double x = gx - pw / 2 + 0.05 + tw / 2 + i % cols * (tw + 0.04);
            double y = 0.4 - th / 2 - (double) (i / cols) * (th + 0.04);
            boolean owned = w.owns(c);
            boolean worn = w.wears(c);
            String tip = "<white>" + c.label + (c.about == null ? " <dark_gray>· <gray>" + c.slot.label : " <dark_gray>· <gray>" + c.about);
            int first = drawn();
            hot(x, y, tw, th, DARK, DARK_HOVER, c == picked ? WHITE : worn ? SMP_GREEN : FRAME, tip, () -> {
                picked = c == picked ? null : c;
                petAct = modelTick;
                pickSound();
                render();
            });
            double low = y - th / 2;
            double size = rows == 1 ? 0.4 : c.trail() ? 0.2 : 0.25;
            item(x, rows == 1 ? y + 0.12 : y + 0.075, 0.03, c.item(), size);
            fitText(x, low + (rows == 1 ? 0.22 : 0.135), 0.02, Holo.tech("<white>" + c.label), rows == 1 ? 0.24 : 0.2, tw - 0.08);
            double sy = low + (rows == 1 ? 0.12 : 0.065);
            if (worn) {
                text(x, sy, 0.02, Holo.tech("<#5df0a0>Équipé"), 0.17);
            } else if (owned) {
                text(x, sy, 0.02, Holo.tech("<#8ea4c8>Possédé"), 0.17);
            } else if (c.earned()) {
                icon(x - 0.13, sy, "i_cadenas", Holo.PINK, 0.055);
                text(x + 0.03, sy, 0.02, Holo.tech("<#ff9cc4>À gagner"), 0.17);
            } else {
                text(x, sy, 0.02, Holo.tech((w.coins() >= c.price ? "<#ffc247>" : "<#a08a50>") + SurvivalStats.thousands(c.price)) + " <white>" + Cosmetics.COIN, 0.18);
            }
            group(first, 1.03);
        }

        double ay = -0.755;
        Cosmetic p = picked;
        if (p == null) {
            return;
        }
        text(MODEL_X + 0.12, ay - 0.02, 0.02, Holo.title("<white>" + p.label), 0.36);
        if (w.wears(p)) {
            mainButton(gx, ay, 0.9, Holo.ICE, "Retirer", null, () -> {
                cos.wear(viewer, p, false);
                picked = null;
                sound(Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.6f, 0.8f);
                render();
            });
        } else if (w.owns(p)) {
            mainButton(gx, ay, 0.9, SMP_GREEN, "Équiper", null, () -> {
                cos.wear(viewer, p, true);
                petAct = modelTick;
                sound(Sound.ITEM_ARMOR_EQUIP_GOLD, 0.7f, 1.2f);
                render();
            });
        } else if (p.earned()) {
            stat(gx, ay, 1.3, "<#ff9cc4>Bats l'Arpenteur Spectral");
        } else if (w.coins() >= p.price) {
            mainButton(gx, ay, 0.9, GOLD, "Acheter", "<gray>Il te restera <white>" + SurvivalStats.thousands(w.coins() - p.price) + " XCoins", () -> {
                String error = cos.buy(viewer, p);
                if (error != null) {
                    sound(Sound.ENTITY_VILLAGER_NO, 0.6f, 1f);
                } else {
                    petAct = modelTick;
                    sound(Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
                }
                render();
            });
        } else {
            stat(gx, ay, 0.9, "<gray>Il te manque <white>" + SurvivalStats.thousands(p.price - w.coins()) + " <white>" + Cosmetics.COIN);
        }
    }

    // ───────────────────────────── Le compagnon de l'aperçu ─────────────────────────────

    /** Le compagnon à côté du personnage (vu par lui seul), et le tick de sa dernière caresse. */
    private fr.slipers.xsmp.rig.Rig petRig;
    private Cosmetic petKind;
    private double petX;
    private int petAct = -1000;
    private float petLook;
    private float petPitch;

    private double petY() {
        return petKind == Cosmetic.RENARD || petKind == Cosmetic.GOLEM ? modelFeet : modelFeet + modelH * 0.42;
    }

    private void previewPet(java.util.Collection<Cosmetic> look) {
        Cosmetic kind = look.stream().filter(c -> c.rig() != null).findFirst().orElse(null);
        if (kind == petKind && (kind == null || petRig.valid())) {
            return;
        }
        if (petRig != null) {
            petRig.remove();
            petRig = null;
        }
        petKind = kind;
        if (kind == null) {
            return;
        }
        Location at = place(petX, petY(), MODEL_Z);
        petRig = new fr.slipers.xsmp.rig.Rig(kind.rig(), at, at.getYaw() - 24, (float) (kind.size() * modelScale * 0.88), 3, null, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.addScoreboardTag(CosmeticRig.TAG);
            d.setBrightness(new org.bukkit.entity.Display.Brightness(13, 15));
        });
        petRig.displays().forEach(d -> viewer.showEntity(plugin, d));
    }

    /** Il respire, suit la flèche des yeux, et fait la fête quand on le choisit ou qu'on le caresse. */
    private void animatePet() {
        if (petRig == null || modelTick % 2 != 0) {
            return;
        }
        double at = (modelTick - petAct) / 20.0;
        boolean joy = at < fr.slipers.xsmp.rig.PetAnims.JOY;
        petLook += ((float) Math.clamp((cursorX() - petX) * -70, -60, 60) + 24 - petLook) * 0.2f;
        petPitch += ((float) Math.clamp((cursorY() - petY() - 0.2) * -40, -35, 30) - petPitch) * 0.2f;
        boolean sit = !joy && at > 8 && (petKind == Cosmetic.RENARD || petKind == Cosmetic.GOLEM);
        fr.slipers.xsmp.rig.Frame f = new fr.slipers.xsmp.rig.Frame(modelTick / 20.0, 0, 0, joy ? "joy" : sit ? "sit" : "", joy ? at : at - 8, petLook, petPitch, false, -1);
        petRig.frame(petRig.yaw(), p -> fr.slipers.xsmp.rig.Anims.of(petKind.rig()).pose(p, f));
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
        modelScale = modelH * blocks(MODEL_Z) / 1.8;
        Location feet = place(modelX, modelFeet, MODEL_Z);
        if (model == null || gone(model)) {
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
        previewPet(look);
        light(feet);
    }

    private void wear(ItemStack head, ItemStack chest, ItemStack legs, ItemStack feet) {
        var e = model.getEquipment();
        e.setHelmet(head);
        e.setChestplate(chest);
        e.setLeggings(legs);
        e.setBoots(feet);
    }

    /** Le personnage du joueur, dans cette armure (tête, torse, jambes, pieds), à cet endroit. */
    void dressUp(ItemStack[] armor, double x, double feet, double height) {
        modelX = x;
        modelFeet = feet;
        modelH = height;
        preview(List.of());
        wear(armor[0], armor[1], armor[2], armor[3]);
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
        if (model != null && !gone(model) && modelRig != null) {
            modelTick++;
            double cx = cursorX();
            double cy = cursorY();
            if (Math.abs(cx - modelX) < MODEL_HALF && cy > modelFeet - 0.1 && cy < modelFeet + modelH + 0.1) {
                // La flèche sur le personnage : il se tourne suivant sa position (un demi-tour de chaque côté)
                float target = modelFacing + (float) ((cx - modelX) / MODEL_HALF * 180);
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
            animatePet();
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
        if (coin != null && !gone(coin) && coinBase != null && modelTick % 2 == 0) {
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
        if (petRig != null) {
            petRig.remove();
            petRig = null;
        }
        petKind = null;
        unlight();
    }

    @Override
    protected void onClear() {
        dropPreview();
        dropEmotes();
    }

    /** Le compte à rebours du défi envoyé (à 0, le bandeau s'en va), et celui du vote de la map. */
    @Override
    protected void animate() {
        animateCosmetics();
        if (tab == Tab.FACTION && factionPage != null) {
            factionPage.animate();
        }
        if (emotePage != null) {
            emotePage.animate();
        }
        if (duelPage != null) {
            duelPage.animate();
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
        fitText(0, 0.66, 0.02, c.countdown(), 0.4, 3.4);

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
        columns(1.13, 0.5, -0.34, -col, 0, col);
        column(-col, "i_cadeau", "Cadeau du jour", gift1, gift2);
        column(0, "i_flocon", "25 décembre", "<gray>Cadeau deux fois plus gros", "<gray>avec un disque de musique");
        column(col, "i_etincelles", "Nouvel An", "<gray>Compte à rebours à minuit", "<gray>et feu d'artifice");

        boolean snow = plugin.getConfig().getBoolean("christmas.snow", true);
        double bx = snow ? -0.6 : 0;
        button(bx, -0.5, 1.06, "Écouter « Vive le vent »", null, () -> c.jingle(viewer));
        if (snow) {
            toggle(0.6, -0.5, 1.06, "Neige", plugin.settings().get(viewer, Setting.SNOW), null, () -> {
                boolean now = !plugin.settings().get(viewer, Setting.SNOW);
                plugin.settings().set(viewer.getUniqueId(), Setting.SNOW, now);
                return now;
            });
        }
    }

    private void column(double x, String icon, String title, String line1, String line2) {
        TextDisplay ring = sprite(x, 0.25, 0.012, "anneau_fin", Holo.ICE, 0.72);
        spin(ring, x, 0.25, "anneau_fin", 0.72, x > 0 ? -20 : 20, 20);
        icon(x, 0.25, icon, WHITE, 0.15);
        header(x, 0.0, title);
        fitText(x, -0.12, 0.02, line1, 0.21, 1.02);
        if (!line2.isEmpty()) {
            fitText(x, -0.21, 0.02, line2, 0.21, 1.02);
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
            icon(0, 0.3, "i_amis", OFF_TINT, 0.2);
            fitText(0, 0.12, 0.02, "<gray>Ajoute tes amis à gauche", 0.21, cw);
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
            icon(col, 0.3, "i_profil", OFF_TINT, 0.2);
            fitText(col, 0.12, 0.02, "<gray>Choisis un ami au milieu", 0.21, cw);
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
            toggle(xs[i], -0.66, 1.0, o.label, f.option(viewer.getUniqueId(), o), "<gray>" + o.description, () -> {
                boolean now = !f.option(viewer.getUniqueId(), o);
                f.setOption(viewer, o, now);
                return now;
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
        toggle(x, -0.01, cw, "Pas de dégâts", f.peace(viewer.getUniqueId(), u),
                "<gray>Allumé : vos coups (épée, flèches, potions) ne se touchent plus.\n<gray>" + n + " est prévenu quand tu changes ce réglage.", () -> f.togglePeace(viewer, u));
        double y = -0.14;
        String elsewhere = f.elsewhere(u);
        if (elsewhere != null && !elsewhere.equals(plugin.network().self())) {
            String where = Text.escape(plugin.network().display(elsewhere));
            button(x, y, cw, "Le rejoindre (" + where + ")", "<gray>Aller sur " + where + ", là où est " + n + ".", () -> {
                if (plugin.applications() != null && plugin.applications().gate(viewer) != null) {
                    bar("Il faut d'abord être accepté sur le SMP.");
                    return;
                }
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
                        retext(remove[0], Holo.tech("<red>Sûr ? Clique encore"));
                        return;
                    }
                    confirmRemove = false;
                    bar(f.remove(viewer, u));
                    friend = null;
                    render();
                });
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
            leftFit(lx - lw / 2 + 0.15, y + 0.002, 0.02, Holo.tech("<white>" + k.label), 0.19, 0.6);
            fitText(lx + 0.24, y + 0.002, 0.02, Holo.tech(ks == null ? "<dark_gray>Placement 0/" + Tier.PLACEMENT : Tier.describe(ks.elo, ks.games())), 0.18, 0.46);
            rightText(lx + lw / 2 - 0.05, y + 0.002, 0.02, Holo.tech(ks == null ? "<dark_gray>-" : "<gray>" + ks.elo), 0.19);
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
            fitText(bx, 0.472, 0.02, Holo.tech((on ? "<white>" : "<gray>") + views[i]), 0.2, 0.33);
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
            fitText(rx + 0.08, y + 0.04, 0.02, Holo.tech((done ? "<green>" : "<white>") + Text.escape(g.label())), 0.2, rw - 0.3);
            int cells = 12;
            int full = n * cells / g.target();
            text(rx - 0.02, y - 0.045, 0.02, Holo.title((done ? "<#7dffa8>" : "<#ffcf5c>") + "//".repeat(full) + "<#3b4a69>" + "//".repeat(cells - full)), 0.19);
            rightText(rx + rw / 2 - 0.05, y - 0.045, 0.02, Holo.tech("<white>" + n + "<gray>/" + g.target()), 0.19);
        }
        fitText(rx, -0.38, 0.02, Holo.tech("<gray>Nouveaux défis dans <white>" + fr.slipers.xsmp.duel.Daily.renewIn()
                + " <dark_gray>·</dark_gray> <gray>Réussis en tout : <white>" + st.dailyDone), 0.18, rw);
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
            leftFit(rx - rw / 2 + 0.17, y + 0.002, 0.02, Holo.tech((open ? "<white>" : "<dark_gray>") + e.label), 0.2, 0.7);
            rightText(rx + rw / 2 - 0.05, y + 0.002, 0.02, Holo.tech(on ? "<green>choisi" : open ? "<gray>débloqué" : "<dark_gray>" + e.requirement()), 0.17);
        }
    }

    /** Ses derniers duels, le plus récent en haut ; le détail au survol. */
    private void history(Duels.Stats st, double rx, double rw) {
        List<Duels.Past> past = st.history();
        if (past.isEmpty()) {
            icon(rx, 0.12, "i_horloge", OFF_TINT, 0.2);
            fitText(rx, -0.05, 0.02, Holo.tech("<gray>Pas encore de duel"), 0.22, rw);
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

    /** Or, argent, bronze. */
    private static final Color[] MEDALS = {Color.fromRGB(0xffd166), Color.fromRGB(0xd3dcea), Color.fromRGB(0xe0a06a)};

    /** Le classement d'un kit, ou de tous à la moyenne, et sa place. */
    private void leaderboard(Duels d, UUID me, double rx, double rw) {
        List<Map.Entry<UUID, Duels.Stats>> top = d.top(rankKit, 8);
        if (top.isEmpty()) {
            icon(rx, 0.12, "i_trophee", OFF_TINT, 0.24);
            fitText(rx, -0.07, 0.02, Holo.tech("<gray>Personne n'est encore classé"), 0.22, rw);
        }
        for (int i = 0; i < top.size(); i++) {
            Map.Entry<UUID, Duels.Stats> e = top.get(i);
            boolean mine = e.getKey().equals(me);
            String name = (mine ? "<#ffe46b>" : "<white>") + Text.escape(e.getValue().name);
            int elo = Duels.eloOf(e.getValue(), rankKit);
            Duels.KitStats ks = rankKit == null ? null : e.getValue().peek(rankKit);
            String tier = ks != null ? Tier.describe(ks.elo, ks.games()) : Tier.of(elo).colored();
            if (i < 3) {
                // Le podium : le premier au milieu, un peu plus haut
                double x = rx + (i == 0 ? 0 : i == 1 ? -0.53 : 0.53);
                double h = i == 0 ? 0.5 : 0.43;
                double y = -0.115 + h / 2;
                double size = i == 0 ? 0.2 : 0.16;
                Color c = MEDALS[i];
                frame(x, y, 0.51, h, 0.006, WorldMenu.blend(c, PANEL, 0.86), c);
                sprite(x, y + 0.07, 0.01, "lueur", c, i == 0 ? 1.25 : 1);
                head(x, y + 0.07, 0.02, e.getKey(), e.getValue().name, size);
                text(x - 0.19, y + h / 2 - 0.075, 0.02, Holo.title("<" + String.format("#%06x", c.asRGB() & 0xffffff) + ">" + (i + 1)), i == 0 ? 0.46 : 0.38);
                fitText(x, y - h / 2 + 0.115, 0.02, name, 0.2, 0.45);
                fitText(x, y - h / 2 + 0.05, 0.02, Holo.tech(tier + " <gray>" + elo), 0.17, 0.45);
                continue;
            }
            double y = -0.172 - (i - 3) * 0.066;
            fitText(rx - rw / 2 + 0.08, y, 0.02, Holo.tech("<gray>#" + (i + 1)), 0.18, 0.14);
            head(rx - rw / 2 + 0.19, y, 0.02, e.getKey(), e.getValue().name, 0.052);
            leftFit(rx - rw / 2 + 0.25, y, 0.02, name, 0.18, 0.5);
            fitText(rx + 0.3, y, 0.02, Holo.tech(tier), 0.17, 0.42);
            rightText(rx + rw / 2 - 0.04, y, 0.02, Holo.tech("<gray>" + elo), 0.18);
        }
        int rank = d.rank(me, rankKit);
        fitText(rx, -0.545, 0.02, Holo.tech(rank > 0 ? "<gray>Ta place : <white>#" + rank : "<dark_gray>Tu n'es pas encore dans ce classement"), 0.2, rw);
    }

    // ───────────────────────────── Onglet Inventaires ─────────────────────────────

    private static final Color FIELD = Color.fromRGB(0x060a14);
    private static final Color FIELD_HOVER = Color.fromRGB(0x14203a);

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
        hot(x, y, w, h, active ? FIELD_HOVER : FIELD, FIELD_HOVER, active ? WHITE : LINE,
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
        panel(0.03, WIDTH - 0.12, 1.5);
        separator(-col / 2, 0.69, -0.62);
        separator(col / 2, 0.69, -0.62);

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
        toggle(col, y, cw, "Téléportation", pm.teleport(viewer),
                "<gray>En changeant de profil, te téléporter là où tu étais avec lui.\n<gray>Éteint : tu restes où tu es.", () -> {
                    boolean now = !pm.teleport(viewer);
                    pm.setTeleport(viewer, now);
                    return now;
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
                            retext(delete[0], Holo.tech("<red>Sûr ? Clique encore"));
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
        toggle(0, 0.2, cw, "Copier mon état", draftCopy,
                "<gray>Allumé : reprend ton inventaire, ton Ender, ton XP et ta position.\n<gray>Éteint : un profil vide (vie et faim pleines).", () -> draftCopy = !draftCopy);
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

    // ───────────────────────────── Onglet Paramètres ─────────────────────────────

    private void settings() {
        PlayerSettings settings = plugin.settings();
        PlayerSettingsMenu.Group[] groups = PlayerSettingsMenu.Group.values();
        double col = 0.92;
        double bw = 0.82;
        for (int g = 0; g < groups.length; g++) {
            PlayerSettingsMenu.Group group = groups[g];
            double x = (g - (groups.length - 1) / 2.0) * col;
            frame(x, 0.225, 0.89, 0.95, 0.001, PANEL, PANEL_EDGE);
            fitText(x, 0.58, 0.02, Holo.title("<white>" + group.label), HEADER, 0.8);
            int row = 0;
            for (PlayerSettingsMenu.Option o : PlayerSettingsMenu.OPTIONS) {
                if (o.group() != group || !PlayerSettingsMenu.useful(plugin, o)) {
                    continue;
                }
                toggle(x, 0.435 - row * 0.13, bw, o.name(), settings.get(viewer, o.setting()), String.join("\n", o.description()), () -> {
                    boolean now = !settings.get(viewer, o.setting());
                    settings.set(viewer.getUniqueId(), o.setting(), now);
                    return now;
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
            button(places[slot++], -0.42, 1.0, "Ma carte", "<gray>Ta carte web, avec seulement les zones que tu as explorées\n<gray>(" + plugin.map().exploredChunks(viewer) + " chunks). Le lien arrive dans le chat.", () -> {
                plugin.worldMenus().close(viewer);
                plugin.map().sendLink(viewer, false);
            });
        }
        if (plugin.profiles().allowed(viewer)) {
            button(places[slot++], -0.42, 1.0, "Profils", "<gray>Tes profils d'inventaire et le réglage de téléportation.\n<gray>Profil actif : <white>" + Text.escape(plugin.profiles().activeName(viewer)),
                    () -> show(Tab.INVENTORIES));
        }
        if (viewer.hasPermission(Perms.ADMIN)) {
            toggle(places[slot], -0.42, 1.0, "Ramassage", plugin.pickup().enabled(viewer), "<gray>Réglage admin : quand c'est coupé, tu ne ramasses plus rien au sol.", () -> {
                boolean now = !plugin.pickup().enabled(viewer);
                plugin.pickup().set(viewer, now);
                return now;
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

}
