package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.duel.ArenaTheme;
import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.duel.CustomKit;
import fr.slipers.xsmp.duel.Duels;
import fr.slipers.xsmp.duel.Kit;
import fr.slipers.xsmp.duel.MapPick;
import fr.slipers.xsmp.duel.Match;
import fr.slipers.xsmp.duel.Tier;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Les duels dans l'onglet Jouer du lobby, étape par étape : le kit, les manches, la map, puis classé, non classé ou un joueur
 * à défier (Training : le bot). Et la suite : la file d'attente, le vote de la map, le compte à rebours, le résultat.
 */
final class DuelPage {

    private enum Step {
        KIT("Kit"), ROUNDS("Manches"), MAP("Map"), MODE("Mode"), BOT("Bot"), PLAYERS("Joueur");

        final String label;

        Step(String label) {
            this.label = label;
        }
    }

    /** Hauteur du titre, place de la fiche de gauche et milieu de la partie droite : comme pour les donjons et les mini-jeux. */
    private static final double TITLE_Y = 0.69;
    private static final double POSTER_X = -1.21;
    private static final double POSTER_Y = -0.055;
    private static final double RIGHT = 0.575;
    /** La photo de l'arène, en haut de la fiche ; sa taille (à l'échelle 1). */
    private static final double PHOTO_Y = POSTER_Y + 0.2035;
    private static final double PHOTO_W = 276 / Holo.DENSITY;
    private static final double PHOTO_H = 200 / Holo.DENSITY;
    private static final Color DIM = Color.fromRGB(0xb9b9c4);
    private static final Color GOLD = Color.fromRGB(0xffcf4d);
    private static final Color GREEN = Color.fromRGB(0x7dffa8);
    private static final Color RED = Color.fromRGB(0xff8a96);
    /** Bouton principal qu'on ne peut pas utiliser. */
    private static final Color OFF = Color.fromRGB(0x74819c);
    private static final String FAINT = "<#5a6b8c>";
    private static final int PLAYERS = 8;
    /** Rangées de maps visibles à la fois. */
    private static final int ROWS = 2;
    /** La lumière de chaque arène du plugin (comme sur sa photo). */
    private static final Map<String, Integer> LIGHTS = Map.ofEntries(Map.entry("plaine", 0x8be37a), Map.entry("desert", 0xffd27a), Map.entry("mesa", 0xff8a4c), Map.entry("aquatique", 0x43e0d4),
            Map.entry("glace", 0x9edcff), Map.entry("champignons", 0xff7b7b), Map.entry("nether", 0xff5a3c), Map.entry("end", 0xc79bff), Map.entry("oasis", 0x6fe3b4), Map.entry("dojo", 0xff9ecf),
            Map.entry("colisee", 0xffc46b), Map.entry("canyon", 0xff9d5c));

    private final WorldHub hub;
    private final XSMPPlugin plugin;
    private final Player viewer;
    private final UUID me;
    /** L'étape en cours (null : fermé). */
    private Step step;
    /** Contre un bot, au lieu d'un joueur. */
    private boolean training;
    /** L'atelier du kit perso, quand il est ouvert (par-dessus les étapes). */
    private KitWorkshop workshop;
    private int page;
    /** L'écran du dernier dessin : ses éléments n'arrivent en fondu que la première fois. */
    private String screen = "";
    private boolean fresh;
    /** La seconde affichée en ce moment dans le décompte (0 : pas de décompte). */
    private int ticking;
    /** Où était la carte qu'on vient de choisir ({x, y, taille}) : la fiche (ou la photo de l'arène) en vient. */
    private double[] ficheFrom;
    private double[] photoFrom;

    /** Première rangée visible des maps (-1 : pas encore affichées), rangées cachées, sens du dernier défilement. */
    private int mapRow = -1;
    private int mapRowsHidden;
    private int mapSlide;
    /** Le dernier défilement des maps : de combien de rangées (une fraction s'il en interrompait un autre), et quand. */
    private double mapSliding;
    private int mapSlidAt;
    /** L'ordre des maps à l'écran : les favorites d'abord, figé tant qu'elles sont affichées (rien ne saute sous la souris). */
    private List<ArenaTheme> mapOrder;
    private boolean mapsShown;

    /** Textes qui changent tout seuls (voir {@link #animate}) : l'attente, le vote, le retour. */
    private TextDisplay clock;
    private Function<Duels, String> clockText;
    private String clockShown;
    private String waiting;

    DuelPage(WorldHub hub, XSMPPlugin plugin, Player viewer) {
        this.hub = hub;
        this.plugin = plugin;
        this.viewer = viewer;
        this.me = viewer.getUniqueId();
    }

    // ───────────────────────────── Ouvrir, défiler ─────────────────────────────

    boolean active() {
        return step != null;
    }

    boolean training() {
        return training;
    }

    void open(boolean bots) {
        training = bots;
        step = Step.KIT;
        workshop = null;
        page = 0;
        screen = "";
    }

    void close() {
        step = null;
        workshop = null;
    }

    /** Avant et après chaque dessin du menu. */
    void begin() {
        mapRowsHidden = 0;
        mapsShown = false;
        clock = null;
        waiting = null;
    }

    void end() {
        if (mapRowsHidden == 0) {
            mapRow = -1; // la liste des maps n'est plus à l'écran
        }
        if (!mapsShown) {
            mapOrder = null;
        }
    }

    /** D'autres maps à voir avec la molette ? */
    boolean scrolling() {
        return mapRowsHidden > 0;
    }

    void scroll(int direction) {
        int next = Math.max(0, Math.min(mapRowsHidden, mapRow + direction));
        if (next != mapRow) {
            mapSlide = next - mapRow;
            mapRow = next;
            hub.sound(Sound.UI_LOOM_SELECT_PATTERN, 0.35f, 1.5f);
            hub.render();
        }
    }

    /** Chaque tick, menu affiché : les secondes qui passent, sans tout redessiner. */
    void animate() {
        Duels d = plugin.duels();
        if (clock != null) {
            String now = clockText.apply(d);
            if (now != null && !now.equals(clockShown)) {
                clockShown = now;
                hub.retext(clock, now);
            }
        }
        if (waiting != null) {
            Duels.QueueEntry q = d.queued(me);
            if (q != null && !waiting.equals(waiting(d, q))) {
                hub.render();
            }
        }
    }

    private void ticking(TextDisplay d, Function<Duels, String> text) {
        clock = d;
        clockText = text;
        clockShown = text.apply(plugin.duels());
    }

    private void refresh() {
        hub.pickSound();
        hub.render();
    }

    private void go(Step to) {
        step = to;
        page = 0;
        hub.sound(Sound.ENTITY_BREEZE_SLIDE, 0.1f, 1.9f);
        refresh();
    }

    /** Les étapes de ce duel : le kit perso n'a que des défis, Training finit par le bot. */
    private List<Step> path(Duels.Prefs pr) {
        return training ? List.of(Step.KIT, Step.ROUNDS, Step.MAP, Step.BOT)
                : pr.kit.custom() ? List.of(Step.KIT, Step.ROUNDS, Step.MAP, Step.PLAYERS) : List.of(Step.KIT, Step.ROUNDS, Step.MAP, Step.MODE, Step.PLAYERS);
    }

    private void next(Duels.Prefs pr) {
        List<Step> path = path(pr);
        go(path.get(Math.min(path.size() - 1, path.indexOf(step) + 1)));
    }

    private void previous(Duels.Prefs pr) {
        List<Step> path = path(pr);
        go(path.get(Math.max(0, path.indexOf(step) - 1)));
    }

    private void screen(String now) {
        fresh = !now.equals(screen);
        screen = now;
    }

    /** L'entrée d'un élément dessiné depuis {@code first} : il monte en fondu, un peu après le précédent. */
    private void enter(int first, double x, double y, int i) {
        if (fresh) {
            hub.appear(first, x, y, 0, -0.1, 0.94, i);
        }
    }

    // ───────────────────────────── Petits morceaux ─────────────────────────────

    private static Color rgb(String hex) {
        return Color.fromRGB(Integer.parseInt(hex.substring(1), 16));
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static Color tint(Kit k) {
        return rgb(k.color());
    }

    private static Color light(ArenaTheme t) {
        Integer c = t == null || t.added() ? null : LIGHTS.get(t.key());
        return c == null ? Holo.ICE : Color.fromRGB(c);
    }

    private static String mapName(MapPick p) {
        return p.theme() != null ? p.theme().label : p.vote() ? "Au vote" : p.awayLabel() != null ? p.awayLabel() : "Au hasard";
    }

    /** Un nom long sur deux lignes, coupé au milieu. */
    static String twoLines(String s) {
        if (s.length() <= 11 || s.indexOf(' ') < 0) {
            return s;
        }
        int best = -1;
        for (int i = s.indexOf(' '); i >= 0; i = s.indexOf(' ', i + 1)) {
            best = best < 0 || Math.abs(i - s.length() / 2) < Math.abs(best - s.length() / 2) ? i : best;
        }
        return s.substring(0, best) + "\n" + s.substring(best + 1);
    }

    /** Des crans : {@code on} allumés sur {@code of}. */
    private static String meter(int on, int of, Color c) {
        return Holo.title("<" + hex(c) + ">" + "//".repeat(on) + "<#3b4a69>" + "//".repeat(of - on));
    }

    /** L'arène en photo ; une map ajoutée par un fichier n'en a pas : son objet, sur un fond de verre. */
    private TextDisplay picture(ArenaTheme t, double x, double y, double z, double k, Color tint) {
        String art = art(t);
        TextDisplay d = hub.sprite(x, y, z, art, tint, k);
        if (art.equals("arene_vide") && t != null) {
            hub.item(x, y + 0.07 * k, z + 0.012, new ItemStack(t.icon()), 0.27 * k);
        }
        return d;
    }

    private static String art(ArenaTheme t) {
        return t != null && !t.added() && Holo.has("arene_" + t.key()) ? "arene_" + t.key() : "arene_vide";
    }

    private void back(String label, String tip, Runnable action) {
        hub.button(POSTER_X, -0.755, 0.52, 0.11, 0.225, label, tip, action);
    }

    // ───────────────────────────── La fiche de gauche ─────────────────────────────

    /** Le duel qui se prépare : l'arène (des lames de lumière tant qu'elle n'est pas choisie) et le kit. {@code change} : changer de kit. */
    private void fiche(Kit kit, ArenaTheme map, Runnable change) {
        double x = POSTER_X;
        double y = POSTER_Y;
        Color c = tint(kit);
        int first = hub.drawn();
        hub.sprite(x, y, 0.004, "affiche_duel", WorldMenu.WHITE, 1);
        if (map != null) {
            int photo = hub.drawn();
            picture(map, x, PHOTO_Y, 0.006, 1, WorldMenu.WHITE);
            if (photoFrom != null) {
                hub.glideSince(photo, x, PHOTO_Y, photoFrom);
            }
            hub.sprite(x - 0.375, y + 0.43, 0.012, "lueur", Color.fromRGB(0x05080f), 1);
            hub.item(x - 0.375, y + 0.43, 0.03, new ItemStack(kit.icon), 0.15);
        } else {
            double iy = y + 0.167;
            hub.sprite(x, iy, 0.008, "lueur", c, 1.9);
            TextDisplay ring = hub.sprite(x, iy, 0.012, "anneau", c, 0.7);
            hub.spin(ring, x, iy, "anneau", 0.7, 24, 20);
            hub.item(x, iy, 0.03, new ItemStack(kit.icon), 0.24);
        }
        TextDisplay edge = hub.sprite(x, y, 0.009, "cadre", c, 1);
        hub.fitText(x, y - 0.19, 0.02, Holo.title("<" + hex(c) + ">" + kit.label), 0.5, 0.9);
        if (change != null) {
            hub.hotArea(x, y + 0.2, 1.05, 0.7, on -> hub.retint(edge, on ? "cadre_on" : "cadre", c), "<gray>Changer de kit.", change);
        }
        if (ficheFrom != null) {
            hub.glideSince(first, x, y, ficheFrom);
        }
    }

    /** Une ligne sous le nom du kit ; {@code value} null : pas encore choisi. Cliquable si {@code action} n'est pas null. */
    private void row(int i, String icon, String name, String value, Color tint, Runnable action) {
        double y = POSTER_Y - 0.31 - i * 0.092;
        int first = hub.drawn();
        if (action != null && value != null) {
            hub.hot(POSTER_X, y, 0.94, 0.08, WorldHub.DARK, WorldHub.DARK_HOVER, WorldHub.FRAME, "<gray>Changer.", action);
        }
        hub.icon(POSTER_X - 0.405, y, icon, value != null ? tint : WorldHub.OFF_TINT, 0.055);
        hub.leftText(POSTER_X - 0.35, y + 0.001, 0.02, Holo.tech((value != null ? "<gray>" : FAINT) + name), 0.17);
        String shown = Holo.tech(value != null ? "<white>" + value : FAINT + "-");
        double room = 0.7 - WorldMenu.textWidth(Holo.tech(name), 0.17);
        hub.rightText(POSTER_X + 0.42, y + 0.001, 0.02, shown, WorldMenu.fit(shown, 0.18, room));
        if (ficheFrom != null) {
            hub.appear(first, POSTER_X, y, 0, -0.05, 1, 3);
        }
    }

    /** Les étapes, au-dessus des choix : un clic retourne à une étape déjà passée. */
    private void stepper(Duels.Prefs pr) {
        List<Step> path = path(pr);
        int at = path.indexOf(step);
        double y = 0.475;
        double gap = 2.2 / path.size();
        Color c = tint(pr.kit);
        hub.bar(RIGHT, y - 0.025, 2.38, 0.2, 0.003, "info", WorldHub.PANEL, null);
        for (int i = 0; i < path.size(); i++) {
            Step s = path.get(i);
            double x = RIGHT + (i - (path.size() - 1) / 2.0) * gap;
            if (i > 0) {
                hub.rect(x - gap / 2, y, gap - 0.13, 0.006, 0.01, i <= at ? c : WorldHub.LINE);
            }
            boolean done = i < at;
            hub.sprite(x, y, 0.012, done ? "pas_fait" : i == at ? "pas_ici" : "pas_apres", i <= at ? c : WorldHub.OFF_TINT, 1);
            hub.text(x, y - 0.075, 0.02, Holo.tech((i == at ? "<white>" : done ? "<gray>" : FAINT) + s.label), 0.15);
            if (done) {
                hub.hotArea(x, y - 0.02, gap - 0.06, 0.16, null, "<gray>Revenir à : <white>" + s.label.toLowerCase(Locale.FRENCH) + "</white>.", () -> go(s));
            }
        }
    }

    /** Une carte de choix, {@code i} sur {@code n} : son icône (ou un nombre) dans un anneau qui tourne. */
    private void card(int i, int n, String icon, Color color, String name, String line, String below, String tip, boolean chosen, Runnable action) {
        double x = RIGHT + (i - (n - 1) / 2.0) * (n > 3 ? 0.605 : 0.7);
        double y = -0.165;
        int first = hub.drawn();
        hub.hotSprite(x, y, 0.56, 0.88, "carte", color, color, 1, chosen, tip, action);
        double iy = y + 0.17;
        TextDisplay ring = hub.sprite(x, iy, 0.014, "anneau", color, 0.66);
        if (icon.startsWith("i_")) {
            hub.icon(x, iy, icon, WorldMenu.WHITE, 0.19);
        } else {
            hub.text(x - 0.012, iy + 0.004, 0.022, Holo.title("<white>" + icon), 1.15);
        }
        hub.fitText(x, y - 0.155, 0.02, Holo.title("<" + hex(color) + ">" + name), 0.38, 0.5);
        hub.fitText(x, y - 0.26, 0.02, Holo.tech("<gray>" + line), 0.18, 0.48);
        hub.fitText(x, y - 0.345, 0.02, below, 0.2, 0.48);
        hub.group(first, 1.045);
        hub.spin(ring, x, iy, "anneau", 0.66, i % 2 == 0 ? 24 : -24, 20);
        enter(first, x, y, i);
    }

    // ───────────────────────────── Les étapes ─────────────────────────────

    /** {@code banner} : le bandeau d'un défi prend la place du titre ; {@code exit} : le bouton Retour de la première étape. */
    void draw(Duels d, boolean banner, Runnable exit) {
        Duels.Prefs pr = d.prefs(me);
        if (workshop != null) {
            screen("atelier");
            workshop.draw(banner, fresh, () -> {
                workshop = null;
                if (d.custom(me).isEmpty()) {
                    step = Step.KIT;
                }
                refresh();
            }, () -> {
                workshop = null;
                pr.kit = Kit.CUSTOM;
                pr.size = 1;
                hub.sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.3f);
                go(Step.ROUNDS);
            });
            return;
        }
        if (!path(pr).contains(step)) {
            step = Step.KIT;
        }
        screen(step + "/" + page + "/" + training);
        if (!banner) {
            hub.pageTitle(TITLE_Y, switch (step) {
                case KIT -> training ? "Training · Ton kit" : "Choisis ton kit";
                case ROUNDS -> "Combien de manches ?";
                case MAP -> "Quelle map ?";
                case MODE -> pr.kit.stake() ? "Avec ou sans mise ?" : "Comment jouer ?";
                case BOT -> "Contre quel bot ?";
                case PLAYERS -> "Qui défier ?";
            });
        }
        if (step == Step.KIT) {
            kits(d, pr);
            hub.button(0, -0.755, 0.46, 0.11, 0.225, "« Retour", "<gray>Revenir au choix du mode.", exit);
        } else {
            int at = path(pr).indexOf(step);
            fiche(pr.kit, at > 2 ? pr.map.theme() : null, () -> go(Step.KIT));
            Color c = tint(pr.kit);
            row(0, "i_sablier", "Manches", at > 1 ? String.valueOf(pr.rounds) : null, c, () -> go(Step.ROUNDS));
            row(1, "i_carte", "Map", at > 2 ? mapName(training && pr.map.vote() ? MapPick.RANDOM : pr.map) : null, c, () -> go(Step.MAP));
            if (path(pr).contains(Step.MODE)) {
                row(2, "i_duel", "Mode", at > 3 ? pr.kit.stake() ? pr.mise ? "<#ffcf4d>Avec mise" : "Sans mise" : "Défi" : null, c, () -> go(Step.MODE));
            }
            stepper(pr);
            back("« Retour", "<gray>Étape précédente.", () -> previous(pr));
            switch (step) {
                case ROUNDS -> rounds(d, pr);
                case MAP -> maps(d, pr);
                case MODE -> {
                    if (pr.kit.stake()) {
                        stakes(d, pr);
                    } else {
                        modes(d, pr);
                    }
                }
                case BOT -> bots(d, pr);
                default -> players(d, pr);
            }
        }
        ficheFrom = null;
        photoFrom = null;
    }

    // ───────────────────────────── 1. Le kit ─────────────────────────────

    private static final double KIT_W = 108 / Holo.DENSITY;
    private static final double KIT_H = 126 / Holo.DENSITY;

    /** Tous les kits en deux rangées, groupe par groupe ; puis le kit perso, et son stuff du SMP (Training : le défi des experts). */
    private void kits(Duels d, Duels.Prefs pr) {
        Duels.Stats st = d.stats(me);
        List<Kit> kits = new ArrayList<>(Kit.playable());
        kits.sort(Comparator.comparing((Kit k) -> k.group)); // l'ordre des kits reste le même dans chaque groupe
        int n = kits.size() + 1;
        int per = Math.max(8, (n + 1) / 2);
        double gap = 3.54 / per;
        double k = Math.min(1, gap / 0.4425);
        for (int i = 0; i < n; i++) {
            double x = (i % per - (per - 1) / 2.0) * gap;
            double y = 0.2 - i / per * 0.6;
            boolean extra = i == kits.size();
            Kit.Group g = extra ? null : kits.get(i).group;
            if (extra || i % per == 0 || kits.get(i - 1).group != g) {
                int last = i;
                while (!extra && last + 1 < kits.size() && (last + 1) % per != 0 && kits.get(last + 1).group == g) {
                    last++;
                }
                groupLabel(x - KIT_W * k / 2, x + (last - i) * gap + KIT_W * k / 2, y + KIT_H * k / 2 + 0.047, extra ? training ? "Défi" : "SMP" : g.label, extra ? GOLD : tint(kits.get(i)));
            }
            int order = i % per / 2 + i / per * 2;
            if (extra) {
                if (training) {
                    mastery(st, x, y, k, order);
                } else {
                    smpCard(d, pr, x, y, k, order);
                }
            } else if (kits.get(i).custom()) {
                ownCard(d, pr, x, y, k, order);
            } else {
                Kit kit = kits.get(i);
                Duels.KitStats ks = st.peek(kit);
                BotLevel beaten = st.beaten(kit);
                String level = training ? meter(beaten == null ? 0 : beaten.ordinal() + 1, 4, beaten == null ? OFF : rgb(beaten.color))
                        : ks == null || !ks.placed() ? meter(ks == null ? 0 : ks.games(), Tier.PLACEMENT, tint(kit)) : Holo.tech(Tier.of(ks.elo).colored());
                String note = training ? beaten == null ? "Aucun bot battu avec ce kit." : "Bot " + beaten.colored() + " <gray>battu."
                        : ks == null || !ks.placed() ? "Placement : <white>" + (ks == null ? 0 : ks.games()) + "/" + Tier.PLACEMENT + "</white> parties classées."
                        : Tier.of(ks.elo).colored() + " <dark_gray>·</dark_gray> <white>" + ks.elo + " ELO";
                small(x, y, k, tint(kit), pr.kit == kit, new ItemStack(kit.icon), kit.label, level, "<white>" + kit.label + " <dark_gray>·</dark_gray> <gray>" + Text.escape(kit.description)
                        + "\n<gray>" + note, order, () -> choose(pr, kit, x, y, k));
            }
        }
    }

    private void choose(Duels.Prefs pr, Kit kit, double x, double y, double k) {
        pr.kit = kit;
        if (!kit.teams()) {
            pr.size = 1;
        }
        ficheFrom = new double[]{x, y, KIT_W * k / PHOTO_W};
        next(pr);
    }

    /** Le nom d'un groupe de kits au-dessus de ses cartes, et son trait. */
    private void groupLabel(double left, double right, double y, String name, Color c) {
        String mm = Holo.tech("<" + hex(c) + ">" + name);
        double w = WorldMenu.textWidth(mm, 0.165);
        hub.leftText(left + 0.01, y, 0.02, mm, 0.165);
        double from = left + w + 0.045;
        if (right - from > 0.05) {
            hub.rect((from + right) / 2, y - 0.002, right - from, 0.004, 0.01, WorldMenu.blend(c, WorldHub.PANEL, 0.5));
        }
    }

    /** Une petite carte de kit : son objet dans la lumière de son groupe, son nom, une ligne. */
    private void small(double x, double y, double k, Color c, boolean chosen, ItemStack stack, String name, String below, String tip, int order, Runnable action) {
        int first = hub.drawn();
        hub.hotSprite(x, y, KIT_W * k, KIT_H * k, "kit", c, c, k, chosen, tip, action);
        hub.sprite(x, y + 0.075 * k, 0.012, "lueur", c, 1.05 * k);
        hub.item(x, y + 0.075 * k, 0.03, stack, 0.165 * k);
        String label = twoLines(name);
        hub.fitText(x, y - 0.095 * k, 0.02, Holo.title("<white>" + label), (label.indexOf('\n') < 0 ? 0.27 : 0.205) * k, 0.345 * k);
        hub.fitText(x, y - 0.186 * k, 0.02, below, 0.165 * k, 0.35 * k);
        hub.group(first, 1.06);
        enter(first, x, y, order);
    }

    /** Le kit qu'il compose lui-même : un clic le joue (ou ouvre l'atelier s'il est vide), le crayon ouvre l'atelier. */
    private void ownCard(Duels d, Duels.Prefs pr, double x, double y, double k, int order) {
        CustomKit own = d.custom(me);
        boolean empty = own.isEmpty();
        ItemStack stack = new ItemStack(Kit.CUSTOM.icon);
        for (int i = 0; i < Kit.SIZE && !empty; i++) {
            if (own.get(i) != null) {
                stack = own.get(i).stack();
                break;
            }
        }
        int count = d.customNames(me).size();
        small(x, y, k, tint(Kit.CUSTOM), pr.kit.custom() && !empty, stack, "Kit perso", Holo.tech(empty ? "<gray>À créer" : "<gray>" + Text.escape(d.customName(me))),
                "<#c79bff>Kit perso</#c79bff> <dark_gray>·</dark_gray> <gray>" + (training ? "le bot a le même." : "ton adversaire a le même, sans ELO.")
                        + (empty ? "\n<gray>Clique : compose-le toi-même." : "\n<gray>Clique : jouer avec <white>" + Text.escape(d.customName(me)) + "</white>" + (count > 1 ? " <dark_gray>(" + count + " kits)" : "")), order, () -> {
                    if (empty) {
                        openWorkshop(d);
                    } else {
                        choose(pr, Kit.CUSTOM, x, y, k);
                    }
                });
        double px = x + 0.145 * k;
        double py = y + 0.17 * k;
        TextDisplay pen = hub.icon(px, py, "i_crayon", tint(Kit.CUSTOM), 0.055 * k);
        hub.hotArea(px, py, 0.1 * k, 0.1 * k, on -> hub.retint(pen, "i_crayon", on ? WorldMenu.WHITE : tint(Kit.CUSTOM)), "<gray>Ouvrir l'atelier : tes kits perso.", () -> openWorkshop(d));
    }

    private void openWorkshop(Duels d) {
        workshop = new KitWorkshop(hub, d);
        hub.sound(Sound.BLOCK_SMITHING_TABLE_USE, 0.5f, 1.2f);
        hub.render();
    }

    /** Pourquoi la carte « SMP » est grisée (null : elle ne l'est pas). */
    private String smpBlocked(Duels d) {
        if (!d.smpReachable()) {
            return "Le réseau ne répond pas pour le moment.";
        }
        Boolean has = d.smpStuff(me);
        if (has == null) {
            return "Un instant, on vérifie ton stuff du SMP…";
        }
        return has ? null : "Tu n'as pas encore de stuff sur le SMP";
    }

    /** Un duel avec une copie de son inventaire du SMP (défi seulement, avec ou sans mise). */
    private void smpCard(Duels d, Duels.Prefs pr, double x, double y, double k, int order) {
        String blocked = smpBlocked(d);
        boolean on = blocked == null;
        small(x, y, k, on ? tint(Kit.STAKE) : WorldHub.OFF_TINT, on && pr.kit == Kit.STAKE, new ItemStack(on ? Kit.STAKE.icon : Material.GRAY_DYE), "Ton stuff", Holo.tech(on ? "<gray>Défi seulement" : FAINT + "Indisponible"),
                on ? "<" + Kit.STAKE.color() + ">Ton stuff du SMP</" + Kit.STAKE.color() + "> <dark_gray>·</dark_gray> <gray>une copie de ton inventaire du SMP.\n<gray>Défi seulement, avec ou sans mise." : "<gray>" + blocked, order, () -> {
                    if (on) {
                        choose(pr, Kit.STAKE, x, y, k);
                    } else {
                        hub.bar(blocked);
                    }
                });
    }

    /** Training : le bot expert battu avec chaque kit donne un tag. */
    private void mastery(Duels.Stats st, double x, double y, double k, int order) {
        int done = st.mastered();
        int all = Kit.ranked().size();
        boolean won = done == all;
        small(x, y, k, won ? GOLD : Holo.ICE, false, new ItemStack(Material.NETHER_STAR), "Maître", Holo.title(won ? "<#7dffa8>Réussi" : "<white>" + done + "<gray>/" + all),
                "<gray>Bats le bot " + BotLevel.EXPERT.colored() + " <gray>avec chaque kit : <white>" + done + "/" + all + "\n<gray>À gagner : le tag " + Duels.MASTER_TAG, order, null);
    }

    // ───────────────────────────── 2. Les manches ─────────────────────────────

    private void rounds(Duels d, Duels.Prefs pr) {
        int[] options = {1, 3, 5};
        Color c = tint(pr.kit);
        for (int i = 0; i < options.length; i++) {
            int n = options[i];
            card(i, options.length, String.valueOf(n), c, n == 1 ? "Manche" : "Manches", n == 1 ? "Mort subite" : "Premier à " + (n / 2 + 1), meter(i + 1, 3, c),
                    "<gray>" + (n == 1 ? "Une seule manche : tout se joue d'un coup." : "Le premier à " + (n / 2 + 1) + " manches gagne."), pr.rounds == n, () -> {
                        pr.rounds = n;
                        next(pr);
                    });
        }
        if (pr.kit.editable()) {
            hub.button(RIGHT, -0.755, 1.0, 0.11, 0.225, "Ranger ce kit" + (d.hasLayout(me, pr.kit) ? " <#7dffa8>rangé" : ""), "<gray>Place les objets de " + pr.kit.label + " où tu veux dans ton inventaire.",
                    () -> hub.bar(d.edit(viewer, pr.kit)));
        } else if (pr.kit.custom()) {
            hub.button(RIGHT, -0.755, 1.0, 0.11, 0.225, "Modifier mon kit", "<gray>Ouvrir l'atelier.", () -> openWorkshop(d));
        }
    }

    // ───────────────────────────── 3. La map ─────────────────────────────

    /** Une map précise, une au hasard, ou au vote juste avant le duel. */
    private void maps(Duels d, Duels.Prefs pr) {
        pr.map = d.fit(pr.kit, pr.map);
        List<ArenaTheme> all = d.maps(pr.kit);
        boolean many = all.size() > 4 * ROWS; // la barre de défilement prend un peu de place à droite
        gallery(all, many ? RIGHT - 0.035 : RIGHT, 0.1, 4, many ? 0.51 : 0.533, t -> pr.map.theme() == t, t -> "<gray>Jouer sur <white>" + t.label + "</white>.", null, (t, from) -> {
            pr.map = MapPick.of(t);
            photoFrom = from;
            next(pr);
        });
        boolean vote = pr.map.vote() && !training;
        boolean random = !vote && pr.map.theme() == null;
        // Seul contre un bot : pas de vote
        option(training ? RIGHT : RIGHT - 0.6, "i_de", "Au hasard", random, "<gray>Une map tirée au sort." + (training ? "" : "\n<gray>En file d'attente : l'adversaire choisit, s'il a une préférence."), () -> {
            pr.map = MapPick.RANDOM;
            next(pr);
        });
        if (!training) {
            option(RIGHT + 0.6, "i_urne", "Au vote", vote, "<gray>Tous les joueurs du duel votent juste avant de commencer.\n<gray>À égalité, la map est tirée au sort parmi les premières.", () -> {
                pr.map = MapPick.VOTE;
                next(pr);
            });
        }
    }

    /** Un choix en bande sous les photos. */
    private void option(double x, String icon, String name, boolean chosen, String tip, Runnable action) {
        double y = -0.655;
        int first = hub.drawn();
        hub.hot(x, y, 1.16, 0.15, chosen ? WorldHub.BTN : WorldHub.DARK, chosen ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER, chosen ? WorldMenu.WHITE : WorldHub.FRAME, tip, action);
        double w = WorldMenu.textWidth(Holo.title(name), 0.34);
        hub.icon(x - w / 2 - 0.05, y, icon, chosen ? Holo.PINK : Holo.ICE, 0.085);
        hub.text(x + 0.05, y + 0.002, 0.02, Holo.title("<white>" + name), 0.34);
        enter(first, x, y, 4);
    }

    /**
     * Les maps en photos autour de {@code cx}, {@code per} par rangée, deux rangées à la fois (la molette montre les autres).
     * {@code extra} : ce qu'on ajoute sur une carte ; {@code action} reçoit la map et la place de sa carte.
     */
    private void gallery(List<ArenaTheme> all, double cx, double top, int per, double k, Predicate<ArenaTheme> selected, Function<ArenaTheme, String> tip, BiConsumer<ArenaTheme, double[]> extra,
                         BiConsumer<ArenaTheme, double[]> action) {
        if (mapOrder == null || mapOrder.size() != all.size() || !mapOrder.containsAll(all)) {
            mapOrder = plugin.duels().favoritesFirst(me, all);
        }
        mapsShown = true;
        List<ArenaTheme> maps = mapOrder;
        double w = PHOTO_W * k;
        double h = PHOTO_H * k;
        double sx = w + 0.028;
        double sy = h + 0.03;
        int rows = (maps.size() + per - 1) / per;
        mapRowsHidden = Math.max(0, rows - ROWS);
        if (mapRow < 0) {
            // À l'ouverture : la rangée de la map déjà choisie
            for (int i = 0; i < maps.size(); i++) {
                mapRow = selected.test(maps.get(i)) ? i / per : mapRow;
            }
        }
        mapRow = Math.max(0, Math.min(mapRowsHidden, mapRow));
        int slide = mapSlide;
        mapSlide = 0;
        // Molette tournée vite : les photos repartent d'où elles en sont, sans sauter en arrière
        int now = org.bukkit.Bukkit.getCurrentTick();
        double shift = slide + (fresh ? 0 : mapSliding * (1 - WorldMenu.glided(now - mapSlidAt)));
        if (Math.abs(shift) < 0.02) {
            shift = 0;
        }
        mapSliding = shift;
        mapSlidAt = now;
        for (int i = mapRow * per; i < Math.min(maps.size(), (mapRow + ROWS) * per); i++) {
            ArenaTheme t = maps.get(i);
            int row = i / per - mapRow;
            int inRow = Math.min(per, maps.size() - i / per * per);
            double x = cx + (i % per - (mapRowsHidden > 0 ? per - 1 : inRow - 1) / 2.0) * sx;
            double y = rows == 1 ? top - sy / 2 : top - row * sy;
            boolean chosen = selected.test(t);
            Color c = light(t);
            String art = art(t);
            int first = hub.drawn();
            TextDisplay image = picture(t, x, y, 0.006, k, chosen ? WorldMenu.WHITE : DIM);
            TextDisplay edge = hub.sprite(x, y, 0.009, chosen ? "cadre_a_on" : "cadre_a", chosen ? Holo.PINK : c, k);
            hub.fitText(x, y - h / 2 + 0.058, 0.02, Holo.title("<white>" + t.label), 0.29, w - 0.08);
            hub.hotArea(x, y, w, h, on -> {
                hub.retint(image, art, on || chosen ? WorldMenu.WHITE : DIM);
                hub.retint(edge, on || chosen ? "cadre_a_on" : "cadre_a", chosen ? Holo.PINK : c);
            }, tip.apply(t), () -> action.accept(t, new double[]{x, y, k}));
            if (extra != null) {
                extra.accept(t, new double[]{x, y});
            }
            hub.group(first, 1.035);
            star(t, x + w / 2 - 0.062, y + h / 2 - 0.066);
            if (shift != 0) {
                // Les photos déjà là glissent depuis leur ancienne place ; la nouvelle rangée grandit en arrivant
                boolean entering = row + slide < 0 || row + slide >= ROWS;
                hub.glideSince(first, x, y, entering ? new double[]{x, y, 0.05} : new double[]{x, y - sy * shift, 1});
            } else {
                enter(first, x, y, i % per + row);
            }
        }
        if (mapRowsHidden > 0) {
            // Barre de défilement : le curseur montre où l'on est
            double bx = cx + per * sx / 2 + 0.046;
            double middle = top - sy / 2;
            double track = sy + h - 0.22;
            double thumb = track * ROWS / rows;
            hub.iconButton(bx, middle + track / 2 + 0.07, 0.085, "i_haut", "<gray>Maps précédentes", () -> scroll(-1));
            hub.iconButton(bx, middle - track / 2 - 0.07, 0.085, "i_bas", "<gray>Maps suivantes", () -> scroll(1));
            hub.rect(bx, middle, 0.02, track, 0.006, WorldHub.DARK);
            hub.rect(bx, middle + track / 2 - thumb / 2 - (track - thumb) * mapRow / mapRowsHidden, 0.02, thumb, 0.01, Holo.ICE);
        }
    }

    /** L'étoile d'une carte, dans son coin en haut à droite : met la map en favori, ou l'enlève. */
    private void star(ArenaTheme t, double x, double y) {
        Duels d = plugin.duels();
        boolean on = d.favorite(me, t);
        TextDisplay star = hub.icon(x, y, on ? "i_etoile" : "i_etoile_vide", on ? GOLD : Color.fromRGB(0xc4d0e6), 0.055);
        hub.hotArea(x, y, 0.1, 0.1, over -> hub.retint(star, on || over ? "i_etoile" : "i_etoile_vide", over ? WorldMenu.WHITE : on ? GOLD : Color.fromRGB(0xc4d0e6)), on ? "<gray>Enlever <white>" + t.label + "</white> de tes favoris."
                : "<gray>Ajouter <white>" + t.label + "</white> à tes favoris : en premier dans la liste, dès la prochaine fois.", () -> {
            d.toggleFavorite(me, t);
            hub.sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, on ? 0.9f : 1.7f);
            hub.render();
        });
    }

    // ───────────────────────────── 4. Comment jouer ─────────────────────────────

    /** Classé, non classé, ou un joueur à défier ; 1 contre 1 ou 2 contre 2 pour les kits d'équipe. */
    private void modes(Duels d, Duels.Prefs pr) {
        if (!pr.kit.teams()) {
            pr.size = 1;
        }
        Duels.KitStats ks = d.stats(me).peek(pr.kit);
        int elo = ks == null ? Tier.START : ks.elo;
        int games = ks == null ? 0 : ks.games();
        card(0, 3, "i_trophee", GOLD, "Classé", Tier.describe(elo, games), waitingLine(d.queueCount(pr.kit, pr.size, true)),
                "<gray>Un adversaire de ton niveau : ton ELO en " + pr.kit.label + " change.\n<gray>Le tien : <white>" + elo, false, () -> hub.bar(d.joinQueue(viewer, pr.kit, pr.size, true, pr.rounds, pr.map)));
        card(1, 3, "i_epee", GREEN, "Non classé", "Sans enjeu", waitingLine(d.queueCount(pr.kit, pr.size, false)),
                "<gray>Un adversaire au hasard, sans ELO.", false, () -> hub.bar(d.joinQueue(viewer, pr.kit, pr.size, false, pr.rounds, pr.map)));
        int online = d.challengeable(viewer).size();
        card(2, 3, "i_groupe", Holo.PINK, "Défier", "Un joueur précis", Holo.tech(online == 0 ? FAINT + "Personne en ligne" : "<#7587a8>" + online + " en ligne"),
                "<gray>Un ami ou un joueur connecté, sans ELO.", false, () -> next(pr));
        if (!pr.kit.teams()) {
            return;
        }
        for (int s = 1; s <= 2; s++) {
            int size = s;
            boolean on = pr.size == size;
            double x = RIGHT + (s == 1 ? -0.36 : 0.36);
            hub.hot(x, -0.735, 0.69, 0.12, on ? WorldHub.BTN : WorldHub.DARK, on ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER, on ? WorldMenu.WHITE : WorldHub.FRAME, "<gray>File d'attente en " + size + " contre " + size + ".", () -> {
                if (pr.size != size) {
                    pr.size = size;
                    refresh();
                }
            });
            hub.icon(x - 0.26, -0.735, s == 1 ? "i_profil" : "i_amis", on ? Holo.PINK : WorldHub.OFF_TINT, 0.065);
            hub.text(x + 0.03, -0.733, 0.02, Holo.tech((on ? "<white>" : "<gray>") + size + " contre " + size), 0.225);
        }
    }

    private static String waitingLine(int n) {
        return Holo.tech(n == 0 ? FAINT + "File vide" : "<#7dffa8>" + n + " en file");
    }

    /** Avec le stuff du SMP : avec ou sans mise, puis un joueur à défier. */
    private void stakes(Duels d, Duels.Prefs pr) {
        boolean open = d.smpStakes();
        card(0, 2, "i_bouclier", GREEN, "Sans mise", "Rien n'est perdu", meter(1, 2, GREEN), "<gray>Chacun se bat avec une copie de son stuff du SMP.\n<gray>Rien n'est perdu, rien n'est gagné.", !pr.mise, () -> {
            pr.mise = false;
            next(pr);
        });
        card(1, 2, "i_cristal", open ? GOLD : OFF, "Avec mise", open ? "Le gagnant prend tout" : "Désactivé", meter(open ? 2 : 0, 2, GOLD),
                open ? "<gray>Avant le duel, chacun pose sa mise : le gagnant récupère les deux au SMP.\n<gray>Le reste de ton stuff ne risque rien." : "<gray>Les duels avec mise sont désactivés sur le SMP.", open && pr.mise, () -> {
                    if (!open) {
                        hub.bar("Les duels avec mise sont désactivés sur le SMP.");
                        return;
                    }
                    pr.mise = true;
                    next(pr);
                });
    }

    /** Training : la difficulté du bot ; le duel part au clic. */
    private void bots(Duels d, Duels.Prefs pr) {
        MapPick map = pr.map.vote() ? MapPick.RANDOM : pr.map;
        BotLevel[] levels = BotLevel.values();
        String[] icons = {"i_feuille", "i_epee", "i_flamme", "i_crane"};
        BotLevel best = pr.kit.custom() ? null : d.stats(me).beaten(pr.kit);
        for (int i = 0; i < levels.length; i++) {
            BotLevel l = levels[i];
            Color c = rgb(l.color);
            boolean beaten = best != null && best.ordinal() >= i;
            card(i, levels.length, icons[i], c, l.label, l.about[0], beaten ? Holo.tech("<#7dffa8>Battu") : meter(i + 1, 4, c),
                    l.colored() + " <dark_gray>·</dark_gray> <gray>" + String.join(", ", l.about) + (beaten ? "\n<#7dffa8>Déjà battu avec ce kit." : "") + "\n<dark_gray>Pas d'ELO, rien dans tes stats.", pr.bot == l, () -> {
                        pr.bot = l;
                        hub.sound(Sound.BLOCK_END_PORTAL_SPAWN, 0.2f, 1.7f);
                        hub.bar(d.startBot(viewer, pr.kit, pr.rounds, l, map));
                    });
        }
        // L'entraînement au combo : un mannequin qui ne se défend pas, une minute
        int record = d.stats(me).comboRecord;
        hub.hot(RIGHT, -0.735, 1.5, 0.13, WorldHub.DARK, WorldHub.DARK_HOVER, WorldHub.FRAME, "<gray>Une minute contre un mannequin qui ne se défend pas.\n<gray>Enchaîne les coups sans pause : bats ton record.",
                () -> hub.bar(d.startDummy(viewer, pr.kit, map)));
        hub.icon(RIGHT - 0.66, -0.735, "i_cible", GOLD, 0.08);
        hub.leftText(RIGHT - 0.58, -0.733, 0.02, Holo.title("<#ffcf4d>Combo"), 0.28);
        hub.rightText(RIGHT + 0.69, -0.733, 0.02, Holo.tech(record == 0 ? "<gray>sur un mannequin" : "<gray>record <white>" + record + " coup" + fr.slipers.xsmp.util.Text.s(record)), 0.2);
    }

    // ───────────────────────────── 5. Qui défier ─────────────────────────────

    /** Les joueurs à défier (ou dont on peut regarder le duel), les amis d'abord. */
    private void players(Duels d, Duels.Prefs pr) {
        boolean smp = pr.kit.stake();
        List<UUID> all = d.challengeable(viewer);
        Set<UUID> friends = plugin.friends() == null ? Set.of() : plugin.friends().friendIds(me);
        int pages = Math.max(1, (all.size() + PLAYERS - 1) / PLAYERS);
        page = Math.min(page, pages - 1);
        hub.frame(RIGHT, -0.085, 2.4, 0.86, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        if (all.isEmpty()) {
            hub.icon(RIGHT, 0.06, "i_groupe", WorldHub.OFF_TINT, 0.26);
            hub.fitText(RIGHT, -0.15, 0.02, Holo.tech("<white>Personne d'autre en ligne"), 0.26, 2.2);
            if (!smp) {
                hub.fitText(RIGHT, -0.25, 0.02, Holo.tech("<gray>En attendant, un bot est toujours prêt."), 0.19, 2.2);
                hub.mainButton(RIGHT, -0.68, 1.3, Holo.ICE, "Contre un bot", "<gray>Le même kit, la même map, dans Training.", () -> {
                    training = true;
                    go(Step.BOT);
                });
            }
            return;
        }
        Duels.Outgoing out = d.outgoing(me);
        for (int i = 0; i < PLAYERS && page * PLAYERS + i < all.size(); i++) {
            UUID u = all.get(page * PLAYERS + i);
            double x = RIGHT + (i % 2 == 0 ? -0.58 : 0.58);
            double y = 0.225 - i / 2 * 0.158;
            String name = d.nameOf(u);
            String n = Text.escape(name);
            String server = d.serverOf(u);
            boolean fighting = d.inDuel(u);
            boolean none = smp && server == null && Boolean.FALSE.equals(d.smpStuff(u));
            boolean sent = out != null && out.to().equals(u) && Duels.secondsLeft(out.at(), System.currentTimeMillis()) > 0;
            int first = hub.drawn();
            hub.hot(x, y, 1.1, 0.13, sent ? WorldHub.BTN : WorldHub.DARK, sent ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER, sent ? WorldMenu.WHITE : none ? WorldHub.LINE : WorldHub.FRAME,
                    fighting ? "<gray>Regarder le duel de " + n + "." : none ? "<gray>" + n + " n'a pas de stuff sur le SMP." : sent ? "<gray>Défi envoyé : " + n + " doit l'accepter."
                            : "<gray>Défier <white>" + n + "</white>." + (server != null ? "\n<gray>Sa demande arrive dans le chat, sur " + Text.escape(server) + "." : ""), none ? null : () -> {
                        if (fighting) {
                            hub.bar(d.spectate(viewer, u));
                            return;
                        }
                        String err = d.challenge(viewer, name, pr.kit, pr.rounds, pr.mise, pr.map);
                        hub.bar(err);
                        if (err == null) {
                            hub.sound(Sound.ITEM_TRIDENT_RETURN, 0.6f, 1.4f);
                        }
                    });
            hub.head(x - 0.46, y, 0.02, u, name, 0.09);
            hub.leftFit(x - 0.38, y + 0.003, 0.02, (friends.contains(u) ? "<#ff8fb8>" : none ? "<dark_gray>" : "<white>") + n + (server != null ? " <dark_gray>" + Text.escape(server) : ""), 0.23, fighting || none ? 0.5 : 0.74);
            if (fighting || none) {
                hub.rightText(x + 0.4, y + 0.002, 0.02, Holo.tech(fighting ? "<#9edcff>En duel" : FAINT + "Sans stuff"), 0.17);
            }
            hub.icon(x + 0.46, y, fighting ? "i_oeil" : sent ? "i_coche" : "i_duel", fighting ? Holo.ICE : sent ? GREEN : none ? WorldHub.LINE : Holo.PINK, 0.065);
            enter(first, x, y, i / 2);
        }
        if (pages > 1) {
            double py = -0.435;
            if (page > 0) {
                hub.iconButton(RIGHT - 0.24, py, 0.1, "i_gauche", null, () -> {
                    page--;
                    refresh();
                });
            }
            hub.text(RIGHT, py, 0.02, Holo.tech("<gray>" + (page + 1) + " / " + pages), 0.2);
            if (page < pages - 1) {
                hub.iconButton(RIGHT + 0.24, py, 0.1, "i_droite", null, () -> {
                    page++;
                    refresh();
                });
            }
        }
    }

    // ───────────────────────────── La file d'attente ─────────────────────────────

    /** Un radar qui cherche, le temps qui passe, et de quoi quitter la file. */
    void queued(Duels d, Duels.QueueEntry q, boolean banner) {
        screen("file" + q.since());
        if (!banner) {
            hub.pageTitle(TITLE_Y, "Recherche d'un adversaire");
        }
        Color c = tint(q.kit());
        fiche(q.kit(), q.map().theme(), null);
        row(0, "i_sablier", "Manches", String.valueOf(q.rounds()), c, null);
        row(1, "i_carte", "Map", mapName(q.map()), c, null);
        row(2, "i_duel", "Mode", (q.ranked() ? "<#ffcf4d>Classé" : "<#7dffa8>Non classé") + (q.size() > 1 ? " <gray>2 contre 2" : ""), c, null);
        back("Quitter la file", "<gray>Arrêter de chercher.", () -> {
            d.leaveQueue(viewer);
            hub.pickSound();
        });

        hub.frame(RIGHT, POSTER_Y, 2.4, 1.16, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        double x = RIGHT - 0.55;
        double k = 1.12;
        int first = hub.drawn();
        hub.sprite(x, POSTER_Y, 0.008, "radar", Holo.ICE, k);
        TextDisplay wave = hub.sprite(x, POSTER_Y, 0.01, "radar_onde", Holo.ICE, k);
        int others = Math.min(7, d.queueCount(q.kit(), q.size(), q.ranked()) - 1);
        Random r = new Random(q.since());
        for (int i = 0; i < others; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            double far = 0.2 + r.nextDouble() * 0.24;
            hub.diamond(x + Math.cos(a) * far, POSTER_Y + Math.sin(a) * far, 0.045, 0.014, Holo.PINK);
        }
        hub.head(x, POSTER_Y, 0.02, viewer, 0.12);
        enter(first, x, POSTER_Y, 0);
        hub.spin(wave, x, POSTER_Y, "radar_onde", k, -36, 6);

        double tx = RIGHT + 0.62;
        hub.text(tx, 0.27, 0.02, Holo.tech("<gray>Tu cherches depuis"), 0.19);
        ticking(hub.text(tx, 0.1, 0.02, time(d), 1.0), this::time);
        int n = others + 1;
        hub.fitText(tx, -0.12, 0.02, Holo.tech(n == 1 ? "<gray>Tu es seul en file pour ce kit" : "<white>" + n + " joueurs <gray>en file pour ce kit"), 0.2, 1.1);
        long fill = d.fillIn(me);
        if (fill >= 0) {
            hub.fitText(tx, -0.21, 0.02, Holo.tech("<#9edcff>Un bot complète dans " + fill + " s"), 0.19, 1.1);
        } else if (q.ranked()) {
            hub.fitText(tx, -0.21, 0.02, Holo.tech(FAINT + "On commence par ceux de ton niveau"), 0.17, 1.1);
        }
        waiting = waiting(d, q);
    }

    private String time(Duels d) {
        Duels.QueueEntry q = d.queued(me);
        long s = q == null ? 0 : (System.currentTimeMillis() - q.since()) / 1000;
        return Holo.title("<white>" + s / 60 + ":" + String.format("%02d", s % 60));
    }

    /** Ce qui change dans la file : la page n'est redessinée que pour ça. */
    private String waiting(Duels d, Duels.QueueEntry q) {
        return d.queueCount(q.kit(), q.size(), q.ranked()) + "/" + d.fillIn(me);
    }

    // ───────────────────────────── Le départ ─────────────────────────────

    /** Avant le duel : le vote de la map, puis les deux camps face à face et le compte à rebours. */
    void starting(Duels d, Match m) {
        if (m.state() == Match.State.VOTING) {
            vote(d, m);
            return;
        }
        screen("depart" + m.id());
        hub.pageTitle(TITLE_Y, m.dummy() ? "Entraînement au combo" : m.training() ? "Training" : m.ranked() ? "Duel classé" : "Duel");
        ArenaTheme t = m.theme();
        Color c = light(t);
        double y = 0.02;
        double k = 1.3;
        int first = hub.drawn();
        // Sans photo de cette map, rien au milieu : un bloc en relief passerait devant le décompte
        hub.sprite(0, y, 0.006, art(t), DIM, k);
        hub.sprite(0, y, 0.009, "cadre_a_on", c, k);
        hub.sprite(0, y + 0.09, 0.012, "lueur", Color.fromRGB(0x05080f), 2.6);
        TextDisplay ring = hub.sprite(0, y + 0.09, 0.014, "anneau", c, 0.95);
        boolean loading = m.state() == Match.State.COUNTDOWN && m.countdown() <= 0;
        int left = m.state() == Match.State.COUNTDOWN && !loading ? m.countdown() : 0;
        int number = hub.drawn();
        hub.text(-0.01, y + 0.09, 0.03, Holo.title(left > 0 ? "<white>" + left : "<#9edcff>V<#ff5c9e>S"), left > 0 ? 1.8 : 1.35);
        String name = Holo.title("<white>" + (t == null ? "Map au vote" : t.label));
        double size = WorldMenu.fit(name, 0.42, 1.05);
        if (t != null && art(t).equals("arene_vide")) {
            double half = WorldMenu.textWidth(name, size) / 2;
            hub.item(-half - 0.02, y - 0.33, 0.02, new ItemStack(t.icon()), 0.1);
            hub.text(0.06, y - 0.335, 0.02, name, size);
        } else {
            hub.text(0, y - 0.335, 0.02, name, size);
        }
        hub.fitText(0, y - 0.43, 0.02, Holo.tech(m.kit().colored() + " <gray>· " + (m.rounds() == 1 ? "1 manche" : m.rounds() + " manches")), 0.2, 1.2);
        enter(first, 0, y, 0);
        if (left > 0 && left != ticking && !fresh) {
            // Chaque seconde, le nombre arrive en grand et se pose
            hub.glideSince(number, 0, y + 0.09, new double[]{0, y + 0.09, 1.4});
        }
        ticking = left;
        hub.spin(ring, 0, y + 0.09, "anneau", 0.95, 30, 10);
        int mine = Math.max(0, m.team(me));
        side(d, m, mine, -1.27, y, Holo.ICE);
        side(d, m, 1 - mine, 1.27, y, Holo.PINK);

        double by = -0.62;
        if (loading) {
            // La même barre que dans l'arène, où elle continue jusqu'à 100 %
            int part = m.loading();
            hub.text(0, by, 0.02, Holo.tech("<gray>Chargement de l'arène  <white>" + part + " %"), 0.22);
            hub.rect(0, by - 0.075, 2.02, 0.032, 0.006, WorldHub.LINE);
            hub.rect(0, by - 0.075, 2.0, 0.02, 0.008, WorldHub.PANEL);
            if (part > 0) {
                double w = 2.0 * part / 100;
                hub.rect(-1 + w / 2, by - 0.075, w, 0.02, 0.012, Holo.PINK);
            }
        } else {
            hub.text(0, by - 0.03, 0.02, Holo.tech(m.state() == Match.State.WAITING ? "<gray>En attente des joueurs…" : "<gray>Départ dans l'arène dans <white>" + m.countdown() + " s"), 0.23);
        }
    }

    /** Un des deux camps : ses têtes, ses noms, son niveau. */
    private void side(Duels d, Match m, int team, double x, double y, Color c) {
        List<UUID> all = m.teams().get(team);
        int first = hub.drawn();
        double w = 0.98;
        hub.frame(x, y, w, PHOTO_H * 1.3, 0.004, WorldHub.PANEL, c);
        hub.fitText(x, y + 0.42, 0.02, Holo.tech("<" + hex(c) + ">" + (all.contains(me) ? all.size() > 1 ? "Ton équipe" : "Toi" : all.size() > 1 ? "Adversaires" : "Adversaire")), 0.18, w - 0.1);
        int n = all.size();
        double h = n == 1 ? 0.36 : 0.26;
        for (int i = 0; i < n; i++) {
            UUID u = all.get(i);
            double hx = x + (i - (n - 1) / 2.0) * 0.42;
            hub.sprite(hx, y + 0.12, 0.008, "lueur", c, h * 5);
            face(hx, y + 0.12, m.isBot(u), m.dummy(), m.level(), u, m.name(u), h);
            String name = Text.escape(m.name(u));
            hub.fitText(hx, y - 0.17, 0.02, m.isBot(u) && !m.dummy() ? m.level().colored() : "<white>" + name, n == 1 ? 0.34 : 0.24, n == 1 ? w - 0.12 : 0.4);
            hub.fitText(hx, y - 0.28, 0.02, Holo.tech(level(d, m, u)), 0.19, n == 1 ? w - 0.12 : 0.4);
        }
        enter(first, x, y, 2);
    }

    private static String level(Duels d, Match m, UUID u) {
        if (m.isBot(u)) {
            return m.dummy() ? "<gray>Il ne se défend pas" : "<gray>Bot";
        }
        Duels.KitStats ks = m.kit().custom() || m.kit().stake() ? null : d.stats(u).peek(m.kit());
        if (ks == null || !ks.placed()) {
            return m.ranked() ? "<gray>En placement" : FAINT + "Pas encore classé";
        }
        return Tier.of(ks.elo).colored() + " <gray>" + ks.elo;
    }

    /** La tête d'un joueur, celle du skin d'un bot, ou le mannequin d'entraînement. */
    private void face(double x, double y, boolean bot, boolean dummy, BotLevel level, UUID id, String name, double h) {
        if (dummy && bot) {
            hub.item(x, y, 0.03, new ItemStack(Material.ARMOR_STAND), h);
        } else if (bot && level != null) {
            hub.glyph(x, y, 0.02, Component.object(ObjectContents.playerHead().texture(level.face()).hat(true).build()), h);
        } else {
            hub.head(x, y, 0.02, id, name, h);
        }
    }

    // ───────────────────────────── Le vote ─────────────────────────────

    /** Vote de la map : un clic pour voter, un autre pour changer d'avis ; la tête de chacun sur la map qu'il veut. */
    private void vote(Duels d, Match m) {
        screen("vote" + m.id());
        MapPick mine = m.voted(me);
        hub.pageTitle(TITLE_Y, "Votez pour la map");
        int team = Math.max(0, m.team(me));
        hub.fitText(0, 0.575, 0.02, Holo.tech(m.kit().colored() + " <dark_gray>·</dark_gray> <white>" + Text.escape(m.teamNames(team)) + " <gray>contre <white>" + Text.escape(m.teamNames(1 - team))), 0.2, 3);
        double k = 0.585;
        List<ArenaTheme> maps = m.choices().stream().map(MapPick::theme).filter(java.util.Objects::nonNull).toList();
        gallery(maps, 0, 0.29, 5, k, t -> mine != null && mine.theme() == t, t -> "<gray>Voter pour <white>" + t.label + "</white>.",
                (t, at) -> voters(m, MapPick.of(t), at[0] - PHOTO_W * k / 2 + 0.085, at[1] + PHOTO_H * k / 2 - 0.08), (t, from) -> cast(d, MapPick.of(t)));
        boolean random = MapPick.RANDOM.equals(mine);
        double y = -0.52;
        hub.hot(0, y, 1.3, 0.15, random ? WorldHub.BTN : WorldHub.DARK, random ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER, random ? WorldMenu.WHITE : WorldHub.FRAME, "<gray>Voter pour une map tirée au sort.", () -> cast(d, MapPick.RANDOM));
        hub.icon(-WorldMenu.textWidth(Holo.title("Au hasard"), 0.34) / 2 - 0.05, y, "i_de", random ? Holo.PINK : Holo.ICE, 0.085);
        hub.text(0.05, y + 0.002, 0.02, Holo.title("<white>Au hasard"), 0.34);
        voters(m, MapPick.RANDOM, 0.44, y);
        ticking(hub.text(0, -0.7, 0.02, voteText(m), 0.24), x -> voteText(m));
    }

    private void voters(Match m, MapPick pick, double x, double y) {
        int i = 0;
        for (UUID u : m.participants()) {
            if (pick.equals(m.voted(u))) {
                hub.head(x + i++ * 0.11, y, 0.024, u, m.name(u), 0.09);
            }
        }
    }

    private static String voteText(Match m) {
        return Holo.tech("<gray>Fin du vote dans <white>" + m.voteSeconds() + " s");
    }

    private void cast(Duels d, MapPick pick) {
        hub.pickSound();
        hub.bar(d.vote(viewer, pick));
    }

    // ───────────────────────────── Le résultat ─────────────────────────────

    /** Victoire ou défaite : le score, l'ELO, les chiffres du combat, puis la revanche ou le retour. */
    void result(Duels d, Duels.Result r) {
        screen("fin" + r.matchId());
        boolean solo = r.bot() != null && r.teams().stream().allMatch(t -> t.size() == 1);
        hub.pageTitle(TITLE_Y, r.dummy() ? "Entraînement au combo" : solo ? "Training" : r.ranked() ? "Duel classé" : "Duel");
        Color c = tint(r.kit());
        fiche(r.kit(), r.arena(), null);
        row(0, "i_carte", "Map", r.arena() == null ? "-" : r.arena().label, c, null);
        if (!r.dummy()) {
            row(1, "i_sablier", "Manches", String.valueOf(r.rounds()), c, null);
            if (r.bot() != null) {
                row(2, "i_cible", "Bot", r.bot().colored(), rgb(r.bot().color), null);
            } else {
                row(2, "i_duel", "Mode", r.ranked() ? "<#ffcf4d>Classé" : r.kit().stake() ? r.stake() == null ? "Sans mise" : "<#ffcf4d>Avec mise" : "Non classé", c, null);
            }
        }
        hub.frame(RIGHT, POSTER_Y, 2.4, 1.16, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        if (r.dummy()) {
            combo(r);
        } else {
            fought(r, solo);
        }
        buttons(d, r, solo);
    }

    private void combo(Duels.Result r) {
        int best = r.fight() == null ? 0 : r.fight().combo();
        boolean record = best > 0 && best >= r.comboRecord();
        int first = hub.drawn();
        TextDisplay ring = hub.sprite(RIGHT, 0.1, 0.01, "anneau", GOLD, 1.05);
        hub.text(RIGHT - 0.01, 0.14, 0.02, Holo.title("<white>" + best), 1.2);
        hub.text(RIGHT, -0.045, 0.02, Holo.tech("<gray>coups d'affilée"), 0.17);
        enter(first, RIGHT, 0.1, 0);
        hub.spin(ring, RIGHT, 0.1, "anneau", 1.05, 24, 20);
        hub.fitText(RIGHT, -0.4, 0.02, record ? Holo.title("<#ffcf4d>Nouveau record !") : Holo.tech("<gray>Ton record : <white>" + r.comboRecord() + " coup" + Text.s(r.comboRecord())), record ? 0.42 : 0.24, 2.2);
        hub.fitText(RIGHT, -0.52, 0.02, Holo.tech(FAINT + "Rien ne compte dans tes stats"), 0.18, 2.2);
    }

    private void fought(Duels.Result r, boolean solo) {
        Color c = r.won() ? GREEN : RED;
        hub.text(RIGHT, 0.385, 0.02, Holo.title("<" + hex(c) + ">" + (r.won() ? "Victoire" : "Défaite")), 0.68);
        int mine = r.teams().getFirst().contains(me) ? 0 : 1;
        int first = hub.drawn();
        double y = 0.14;
        for (int s = 0; s < 2; s++) {
            List<UUID> team = r.teams().get(s == 0 ? mine : 1 - mine);
            double x = RIGHT + (s == 0 ? -0.76 : 0.76);
            Color edge = s == 0 ? Holo.ICE : Holo.PINK;
            hub.sprite(x, y + 0.03, 0.008, "lueur", edge, 1.25);
            for (int i = 0; i < team.size(); i++) {
                UUID u = team.get(i);
                face(x + (i - (team.size() - 1) / 2.0) * 0.24, y + 0.03, u.equals(r.botId()), false, r.bot(), u, r.names().getOrDefault(u, "?"), team.size() == 1 ? 0.2 : 0.16);
            }
            hub.fitText(x, y - 0.12, 0.02, "<white>" + Text.escape(String.join(" et ", team.stream().map(u -> r.names().getOrDefault(u, "?")).toList())), 0.22, 0.76);
        }
        String[] score = r.scoreline().split(" - "); // celui du gagnant d'abord
        hub.text(RIGHT - 0.01, y, 0.02, Holo.title("<white>" + (r.won() || score.length < 2 ? r.scoreline() : score[1] + " - " + score[0])), 0.85);
        enter(first, RIGHT, y, 1);
        rating(r, solo);
        numbers(r.fight());
    }

    /** L'ELO gagné ou perdu et sa place dans la division ; sinon, pourquoi rien ne bouge. */
    private void rating(Duels.Result r, boolean solo) {
        double y = -0.135;
        int first = hub.drawn();
        if (!r.ranked()) {
            String line = r.kit().stake() ? r.stake() == null ? "<gray>Sans mise : rien n'est perdu, rien n'est gagné" : r.won() ? "<#ffcf4d>Tu remportes la mise (" + Text.escape(r.stake()) + ") : elle t'attend au SMP"
                    : "<#ff8a96>La mise part chez l'adversaire <gray>· ton vrai inventaire n'a pas bougé" : r.bot() == null ? "<gray>Non classé : pas d'ELO en jeu"
                    : solo ? "<gray>Entraînement : rien ne compte dans tes stats" : "<gray>Avec un bot : rien ne compte dans tes stats";
            hub.fitText(RIGHT, y - 0.03, 0.02, Holo.tech(line), 0.21, 2.2);
            enter(first, RIGHT, y, 2);
            return;
        }
        int delta = r.eloAfter() - r.eloBefore();
        String before = Tier.describe(r.eloBefore(), r.games() - 1);
        String after = Tier.describe(r.eloAfter(), r.games());
        boolean moved = !before.equals(after) && r.games() > Tier.PLACEMENT;
        hub.text(RIGHT, y + 0.02, 0.02, Holo.title("<white>" + r.eloAfter() + " <gray>ELO  " + (delta >= 0 ? "<#7dffa8>+" : "<#ff8a96>") + delta), 0.32);
        double w = 1.0;
        double by = y - 0.065;
        boolean placed = r.games() >= Tier.PLACEMENT;
        double part = placed ? r.eloAfter() < Tier.BASE ? 0 : Math.floorMod(r.eloAfter() - Tier.BASE, Tier.STEP) / (double) Tier.STEP : r.games() / (double) Tier.PLACEMENT;
        Color c = placed ? rgb(Tier.of(r.eloAfter()).tier().color) : Holo.ICE;
        hub.rect(RIGHT, by, w + 0.02, 0.032, 0.006, WorldHub.LINE);
        hub.rect(RIGHT, by, w, 0.02, 0.008, WorldHub.PANEL);
        if (part > 0) {
            hub.rect(RIGHT - w / 2 + w * part / 2, by, w * part, 0.02, 0.012, c);
        }
        hub.fitText(RIGHT, by - 0.06, 0.02, Holo.tech(moved ? before + " <gray>» " + after : after), 0.2, 2.2);
        enter(first, RIGHT, y, 2);
    }

    /** Les chiffres du combat, en tuiles. */
    private void numbers(Duels.FightLine f) {
        if (f == null) {
            return;
        }
        List<String[]> all = new ArrayList<>(List.of(new String[]{"i_epee", hearts(f.dealt()), "infligés", "Dégâts infligés, en cœurs"}, new String[]{"i_coeur", hearts(f.taken()), "reçus", "Dégâts reçus, en cœurs"},
                new String[]{"i_flamme", String.valueOf(f.combo()), "combo", "Plus long enchaînement de coups"}, new String[]{"i_eclair", String.valueOf(f.crits()), "critiques", "Coups critiques"}));
        if (f.shot() > 0) {
            all.add(new String[]{"i_arc", f.hit() + "/" + f.shot(), "flèches", "Précision à l'arc : " + Math.round(100.0 * f.hit() / f.shot()) + " %"});
        }
        int n = all.size();
        double gap = 2.26 / n;
        double y = -0.45;
        for (int i = 0; i < n; i++) {
            String[] s = all.get(i);
            double x = RIGHT + (i - (n - 1) / 2.0) * gap;
            int first = hub.drawn();
            hub.hot(x, y, gap - 0.03, 0.2, WorldHub.DARK, WorldHub.DARK, WorldHub.LINE, "<gray>" + s[3], null);
            hub.icon(x - gap / 2 + 0.095, y, s[0], Holo.ICE, 0.09);
            hub.fitText(x + 0.045, y + 0.027, 0.02, Holo.title("<white>" + s[1]), 0.36, gap - 0.21);
            hub.fitText(x + 0.045, y - 0.055, 0.02, Holo.tech("<gray>" + s[2]), 0.16, gap - 0.21);
            enter(first, x, y, 3 + i);
        }
    }

    private static String hearts(double hp) {
        return String.format(Locale.FRANCE, "%.1f", hp / 2).replace(",0", "");
    }

    private void buttons(Duels d, Duels.Result r, boolean solo) {
        double y = -0.755;
        String origin = d.origin(me);
        long left = d.returnIn(me);
        Runnable stop = () -> {
            open(solo); // de retour au choix du kit, le sien déjà éclairé
            d.dismissResult(viewer);
        };
        boolean two = origin != null;
        if (origin == null) {
            back("Continuer", "<gray>Revenir au choix du kit.", stop);
        } else {
            String where = plugin.network() == null ? origin : Text.escape(plugin.network().display(origin));
            if (left >= 0) {
                // Le temps qui reste est écrit sur le bouton du retour
                Function<Duels, String> back = x -> Holo.tech("<white>« " + where + " <gray>dans <white>" + Math.max(0, x.returnIn(me)) + " s");
                hub.button(POSTER_X, y, 0.86, 0.11, 0.225, " ", "<gray>Retourner sur " + where + " maintenant.", () -> d.returnNow(viewer));
                ticking(hub.text(POSTER_X, y + 0.003, 0.03, back.apply(d), 0.225), back);
                hub.button(RIGHT - 0.62, y, 0.75, 0.11, 0.225, "Rester ici", "<gray>Ne pas repartir tout de suite.", () -> d.stay(viewer));
            } else {
                back("« " + where, "<gray>Retourner sur " + where + " maintenant.", () -> d.returnNow(viewer));
                hub.button(RIGHT - 0.62, y, 0.75, 0.11, 0.225, "Continuer", "<gray>Revenir au choix du kit.", stop);
            }
        }
        if (r.kit().stake()) {
            return;
        }
        boolean asked = !solo && d.rematchAsked(me);
        boolean offered = !solo && d.rematchOffered(me);
        hub.mainButton(RIGHT + (two ? 0.42 : 0), y, 1.15, asked ? OFF : offered ? GOLD : Holo.PINK, asked ? "Demandée…" : offered ? "Accepter la revanche" : r.dummy() ? "Recommencer" : "Revanche",
                asked ? "<gray>L'adversaire doit encore accepter." : r.dummy() ? "<gray>Une minute de plus." : "<gray>Le même duel, contre les mêmes joueurs.", () -> {
                    if (!asked) {
                        d.askRematch(viewer);
                    }
                });
    }
}
