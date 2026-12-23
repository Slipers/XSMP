package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.cosmetic.Cosmetics;
import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.duel.Duels;
import fr.slipers.xsmp.minigame.Game;
import fr.slipers.xsmp.minigame.Medal;
import fr.slipers.xsmp.minigame.MiniGames;
import fr.slipers.xsmp.minigame.Outcome;
import fr.slipers.xsmp.minigame.Party;
import fr.slipers.xsmp.minigame.Rival;
import fr.slipers.xsmp.minigame.Scores;
import fr.slipers.xsmp.minigame.Stage;
import fr.slipers.xsmp.net.Network;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Les mini-jeux dans l'onglet Jouer du lobby : « Combat » ou « Mini-jeux » (pour Duels comme pour Training), le jeu, la map,
 * la salle où l'on se retrouve, la map qui se prépare et le résultat.
 */
final class MiniPage {

    private enum View { MODE, GAMES, STAGES, RIVALS, ROOMS }

    /** Hauteur du titre, place de l'affiche de gauche et milieu de la partie droite : comme pour les donjons. */
    private static final double TITLE_Y = 0.69;
    private static final double POSTER_X = -1.21;
    private static final double POSTER_Y = -0.055;
    private static final double RIGHT = 0.575;
    private static final Color DIM = Color.fromRGB(0xb9b9c4);
    private static final Color GOLD = Color.fromRGB(0xffcf4d);
    private static final Color GREEN = Color.fromRGB(0x7dffa8);
    /** Bouton principal qu'on ne peut pas utiliser. */
    private static final Color OFF = Color.fromRGB(0x74819c);
    private static final int ROOMS = 6;
    private static final int GUESTS = 6;

    /** Les derniers choix de chacun, gardés tant que le serveur tourne. */
    private static final class Prefs {
        int rounds = 3;
        boolean open = true;
    }

    private static final Map<UUID, Prefs> PREFS = new HashMap<>();

    private final WorldHub hub;
    private final XSMPPlugin plugin;
    private final Player viewer;
    private final UUID me;
    private final Prefs pr;
    /** Null : fermé. */
    private View view;
    private boolean training;
    private Game game;
    private Stage stage;
    private int page;
    /** L'écran du dernier dessin : ses éléments n'arrivent en fondu que la première fois. */
    private String screen = "";
    private boolean fresh;
    /** Où était l'affiche qu'on vient de choisir : elle glisse à gauche. */
    private double posterFrom = Double.NaN;

    MiniPage(WorldHub hub, XSMPPlugin plugin, Player viewer) {
        this.hub = hub;
        this.plugin = plugin;
        this.viewer = viewer;
        this.me = viewer.getUniqueId();
        this.pr = PREFS.computeIfAbsent(me, k -> new Prefs());
    }

    // ───────────────────────────── Ouvrir ─────────────────────────────

    private MiniGames games() {
        MiniGames g = plugin.miniGames();
        return g != null && g.here() ? g : null;
    }

    boolean available() {
        return games() != null;
    }

    /** Une salle, une map qui se prépare ou un résultat : à montrer avant le reste. */
    boolean busy() {
        MiniGames g = games();
        return g != null && (g.outcome(me) != null || g.of(me) != null);
    }

    boolean active() {
        return busy() || view != null && games() != null;
    }

    boolean training() {
        return training;
    }

    /** Le choix « Combat » ou « Mini-jeux ». */
    void openModes(boolean training) {
        this.training = training;
        view = View.MODE;
        page = 0;
    }

    /** Droit au choix du jeu. */
    void openGames(boolean training) {
        this.training = training;
        view = View.GAMES;
        page = 0;
    }

    void close() {
        view = null;
    }

    private void refresh() {
        hub.pickSound();
        hub.render();
    }

    private void go(View to) {
        view = to;
        page = 0;
        hub.sound(Sound.ENTITY_BREEZE_SLIDE, 0.1f, 1.9f);
        refresh();
    }

    /** Dit pourquoi ça n'a pas marché, ou redessine. */
    private void done(String no) {
        if (no != null) {
            hub.bar(no);
            hub.sound(Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
        } else {
            refresh();
        }
    }

    // ───────────────────────────── Dessin ─────────────────────────────

    /** {@code fight} : « Combat » est choisi ; {@code exit} : retour au carrousel. */
    void draw(Runnable fight, Runnable exit) {
        MiniGames g = games();
        Outcome o = g.outcome(me);
        Party party = g.of(me);
        String now = o != null ? "fin" + o.at() : party != null ? (party.started() ? "charge" : "salle") + System.identityHashCode(party) : view + "/" + game + "/" + stage + "/" + page;
        fresh = !now.equals(screen);
        screen = now;
        if (o != null) {
            result(g, o);
        } else if (party != null && party.started()) {
            loading(g, party);
        } else if (party != null) {
            room(g, party);
        } else {
            switch (view) {
                case MODE -> modes(g, fight, exit);
                case GAMES -> gameList(g);
                case STAGES -> stageList(g);
                case RIVALS -> rivals(g);
                case ROOMS -> roomList(g);
            }
        }
        posterFrom = Double.NaN;
    }

    private void back(double x, String label, String tip, Runnable action) {
        hub.button(x, -0.755, 0.52, 0.11, 0.225, label, tip, action);
    }

    /** L'entrée d'un élément dessiné depuis {@code first} : il monte en fondu, un peu après le précédent. */
    private void enter(int first, double x, double y, int i) {
        if (fresh) {
            hub.appear(first, x, y, 0, -0.1, 0.94, i);
        }
    }

    private static Color rgb(String hex) {
        return Color.fromRGB(Integer.parseInt(hex.substring(1), 16));
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static String art(Game g) {
        return "affiche_" + g.stages().get(g == Game.PARKOUR ? 1 : 0).key;
    }

    private static String art(Game g, Stage s) {
        return s == null ? art(g) : "affiche_" + s.key;
    }

    private static String rounds(int n) {
        return n == 1 ? "1 manche" : n + " manches";
    }

    /** L'affiche de gauche : la map, son nom ; elle vient de l'endroit où on l'a choisie. */
    private void side(Game g, Stage s, Runnable change) {
        Color c = rgb(s == null ? g.color : s.color);
        int first = hub.drawn();
        hub.sprite(POSTER_X, POSTER_Y, 0.006, art(g, s), s == null ? DIM : WorldMenu.WHITE, 1);
        TextDisplay edge = hub.sprite(POSTER_X, POSTER_Y, 0.009, "cadre", c, 1);
        if (!Double.isNaN(posterFrom)) {
            hub.glideSince(first, POSTER_X, POSTER_Y, new double[]{posterFrom, POSTER_Y, 1});
        }
        if (change != null) {
            hub.hotArea(POSTER_X, POSTER_Y + 0.2, 1.05, 0.7, on -> hub.retint(edge, on ? "cadre_on" : "cadre", c), "<gray>Changer de map.", change);
        }
        hub.icon(POSTER_X - 0.43, POSTER_Y + 0.47, g.icon, rgb(g.color), 0.11);
        hub.fitText(POSTER_X, POSTER_Y - 0.19, 0.02, Holo.title("<" + hex(c) + ">" + (s == null ? "Au hasard" : s.label)), 0.5, 0.98);
    }

    /** Une ligne sous l'affiche de gauche ; cliquable si {@code action} n'est pas null. */
    private void row(int i, String icon, String name, String value, Color tint, String tip, Runnable action) {
        double y = POSTER_Y - 0.31 - i * 0.092;
        if (action != null) {
            hub.hot(POSTER_X, y, 0.94, 0.08, WorldHub.DARK, WorldHub.DARK_HOVER, WorldHub.FRAME, tip, action);
        }
        hub.icon(POSTER_X - 0.405, y, icon, tint, 0.055);
        hub.leftText(POSTER_X - 0.35, y + 0.001, 0.02, Holo.tech("<gray>" + name), 0.17);
        hub.rightText(POSTER_X + 0.42, y + 0.001, 0.02, Holo.tech("<white>" + value), 0.18);
    }

    // ───────────────────────────── Combat ou mini-jeux ─────────────────────────────

    private void modes(MiniGames g, Runnable fight, Runnable exit) {
        Duels d = plugin.duels();
        hub.pageTitle(TITLE_Y, training ? "Training" : "Duels");
        int queued = d.queueSize();
        int rooms = training ? 0 : g.open(me).size();
        wide(0, "combat", Holo.PINK, "i_duel", "Combat", training ? "Contre un bot, avec tous les kits" : "Classé, non classé, ou un ami à défier",
                (training ? d.training() + " à l'entraînement" : d.playing() + " en duel" + (queued > 0 ? " · " + queued + " en file" : "")),
                training ? "<gray>Choisis ton kit, les manches, la map,\n<gray>puis la difficulté du bot." : "<gray>Choisis ton kit, les manches, la map,\n<gray>puis classé, non classé ou un joueur à défier.", () -> {
                    view = null;
                    hub.sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 1.3f);
                    fight.run();
                });
        int n = g.count(training);
        wide(1, "minijeux", Holo.ICE, "i_manette", "Mini-jeux", "Spleef · TNT Run · Parkour · Élytres",
                n + (training ? " à l'entraînement" : " en jeu") + (rooms > 0 ? " · " + rooms + (rooms > 1 ? " salles ouvertes" : " salle ouverte") : ""),
                training ? "<gray>Contre des bots, un fantôme, ou ton propre record." : "<gray>De 2 à " + MiniGames.MAX + " joueurs, dans des maps dessinées pour ça.", () -> go(View.GAMES));
        back(0, "« Retour", "<gray>Revenir au menu.", () -> {
            view = null;
            hub.pickSound();
            exit.run();
        });
        invitation(g);
    }

    /** Une grande affiche en largeur : {@code i} 0 à gauche, 1 à droite. */
    private void wide(int i, String name, Color c, String icon, String title, String line, String count, String tip, Runnable action) {
        double x = i == 0 ? -0.86 : 0.86;
        double y = POSTER_Y;
        int first = hub.drawn();
        String art = "affiche_" + name;
        TextDisplay image = hub.sprite(x, y, 0.006, art, DIM, 1);
        TextDisplay edge = hub.sprite(x, y, 0.009, "cadre_l", c, 1);
        hub.icon(x - 0.67, y + 0.45, icon, c, 0.15);
        hub.fitText(x, y - 0.3, 0.02, Holo.title("<white>" + title), 0.8, 1.45);
        hub.fitText(x, y - 0.435, 0.02, Holo.tech("<" + hex(c) + ">" + line), 0.23, 1.5);
        hub.fitText(x, y - 0.525, 0.02, Holo.tech("<#7587a8>" + count), 0.17, 1.4);
        hub.hotArea(x, y, 1.61, 1.16, on -> {
            hub.retint(image, art, on ? WorldMenu.WHITE : DIM);
            hub.retint(edge, on ? "cadre_l_on" : "cadre_l", c);
        }, tip, action);
        hub.group(first, 1.025);
        enter(first, x, y, i * 2);
    }

    /** Quelqu'un l'invite : un bouton pour entrer directement dans sa salle. */
    private void invitation(MiniGames g) {
        Party p = training ? null : g.open(me).stream().filter(x -> g.invited(me, x)).findFirst().orElse(null);
        if (p != null) {
            hub.mainButton(1.05, -0.755, 1.2, GREEN, "Rejoindre " + Text.escape(p.ownerName()), p.game().colored() + " <gray>· " + (p.stage() == null ? "map au hasard" : p.stage().label) + "\n<gray>"
                    + Text.escape(p.ownerName()) + " t'attend dans sa salle.", () -> done(g.join(viewer, p)));
        }
    }

    // ───────────────────────────── Le jeu ─────────────────────────────

    private void gameList(MiniGames g) {
        hub.pageTitle(TITLE_Y, training ? "Mini-jeux · Training" : "Mini-jeux");
        Game[] all = Game.values();
        String[] lines = {"Creuse sous les autres", "Ne t'arrête jamais", "Saute jusqu'au bout", "Fonce dans les anneaux"};
        double k = 0.82;
        for (int i = 0; i < all.length; i++) {
            Game q = all[i];
            double x = (i - 1.5) * 0.925;
            double y = POSTER_Y + 0.03;
            Color c = rgb(q.color);
            String art = art(q);
            int first = hub.drawn();
            TextDisplay image = hub.sprite(x, y, 0.006, art, DIM, k);
            TextDisplay edge = hub.sprite(x, y, 0.009, "cadre", c, k);
            hub.icon(x - 0.335, y + 0.37, q.icon, c, 0.12);
            hub.fitText(x, y - 0.25, 0.02, Holo.title("<" + q.color + ">" + q.label), 0.5, 0.78);
            hub.fitText(x, y - 0.345, 0.02, Holo.tech("<gray>" + lines[i]), 0.17, 0.78);
            progress(g, q, x, y - 0.42);
            hub.hotArea(x, y, 0.86, 0.95, on -> {
                hub.retint(image, art, on ? WorldMenu.WHITE : DIM);
                hub.retint(edge, on ? "cadre_on" : "cadre", c);
            }, q.colored() + "\n<gray>" + q.about + (q.floor ? "\n<dark_gray>3 sols, en manches" : "\n<dark_gray>Au chrono, avec des médailles à gagner"), () -> {
                game = q;
                go(View.STAGES);
            });
            hub.group(first, 1.035);
            enter(first, x, y, i);
        }
        back(0, "« Retour", "<gray>Combat ou mini-jeux.", () -> go(View.MODE));
        if (!training) {
            int rooms = g.open(me).size();
            hub.button(-1.05, -0.755, 0.9, 0.11, 0.225, rooms == 0 ? "<gray>Aucune salle ouverte" : "Salles ouvertes <#7dffa8>" + rooms, "<gray>Les salles des autres joueurs.", () -> go(View.ROOMS));
            invitation(g);
        }
    }

    /** Sous le nom d'un jeu : ses victoires ; à l'entraînement, les bots battus ou les médailles. */
    private void progress(MiniGames g, Game q, double x, double y) {
        Scores s = g.scores();
        if (!training) {
            int won = s.wins(me, q);
            int played = s.played(me, q);
            hub.fitText(x, y, 0.02, Holo.tech(played == 0 ? "<#5a6b8c>Pas encore joué" : "<#7587a8>" + won + (won > 1 ? " victoires" : " victoire") + " sur " + played), 0.15, 0.76);
            return;
        }
        if (q.floor) {
            BotLevel[] levels = BotLevel.values();
            for (int i = 0; i < levels.length; i++) {
                boolean won = s.beaten(me, q, levels[i]);
                hub.icon(x + (i - 1.5) * 0.085, y, won ? "i_etoile" : "i_etoile_vide", won ? rgb(levels[i].color) : WorldHub.OFF_TINT, 0.06);
            }
            return;
        }
        List<Stage> maps = q.stages();
        for (int i = 0; i < maps.size(); i++) {
            Medal m = s.medal(maps.get(i), s.best(me, maps.get(i)));
            hub.icon(x + (i - (maps.size() - 1) / 2.0) * 0.1, y, "i_trophee", m == null ? WorldHub.OFF_TINT : rgb(m.color), 0.07);
        }
    }

    // ───────────────────────────── La map ─────────────────────────────

    private void stageList(MiniGames g) {
        hub.pageTitle(TITLE_Y, game.label);
        Scores sc = g.scores();
        List<Stage> all = game.stages();
        for (int i = 0; i < all.size(); i++) {
            Stage s = all.get(i);
            double x = (i - (all.size() - 1) / 2.0) * 1.3;
            double y = POSTER_Y;
            Color c = rgb(s.color);
            String art = "affiche_" + s.key;
            int first = hub.drawn();
            TextDisplay image = hub.sprite(x, y, 0.006, art, DIM, 1);
            TextDisplay edge = hub.sprite(x, y, 0.009, "cadre", c, 1);
            hub.leftText(x - 0.45, y + 0.535, 0.02, Holo.tech("<" + s.color + ">0" + (i + 1)), 0.24);
            hub.fitText(x, y - 0.31, 0.02, Holo.title("<" + s.color + ">" + s.label), 0.66, 0.92);
            hub.fitText(x, y - 0.43, 0.02, Holo.tech("<gray>" + s.about), 0.17, 0.96);
            String tip = s.colored() + "\n<gray>" + s.about + ".";
            if (!game.floor) {
                int best = sc.best(me, s);
                Medal m = sc.medal(s, best);
                Scores.Best top = sc.record(s);
                if (m != null) {
                    hub.icon(x + 0.42, y + 0.47, "i_trophee", rgb(m.color), 0.11);
                }
                hub.fitText(x, y - 0.52, 0.02, Holo.tech(best == 0 ? "<#5a6b8c>Pas encore de temps" : "<#7587a8>Ton record <white>" + Scores.time(best)), 0.17, 0.9);
                tip += (top == null ? "" : "\n<gray>Record du serveur : <white>" + Scores.time(top.ticks()) + "</white> <dark_gray>(" + Text.escape(top.name()) + ")") + next(sc, s, m);
            }
            hub.hotArea(x, y, 1.05, 1.16, on -> {
                hub.retint(image, art, on ? WorldMenu.WHITE : DIM);
                hub.retint(edge, on ? "cadre_on" : "cadre", c);
            }, tip, () -> {
                posterFrom = x;
                if (training) {
                    stage = s;
                    go(View.RIVALS);
                } else {
                    stage = s;
                    done(g.create(viewer, game, s, pr.rounds, pr.open));
                }
            });
            hub.group(first, 1.03);
            enter(first, x, y, i * 2);
        }
        if (training) {
            back(0, "« Retour", "<gray>Choisir un autre jeu.", () -> go(View.GAMES));
            return;
        }
        back(-1.05, "« Retour", "<gray>Choisir un autre jeu.", () -> go(View.GAMES));
        hub.mainButton(0, -0.755, 1.05, rgb(game.color), "Map au hasard", "<gray>Tirée au sort à chaque partie.", () -> {
            stage = null;
            done(g.create(viewer, game, null, pr.rounds, pr.open));
        });
    }

    /** La prochaine médaille à décrocher, pour l'infobulle. */
    private static String next(Scores sc, Stage s, Medal has) {
        int i = has == null ? 0 : has.ordinal() + 1;
        if (i >= Medal.values().length || sc.target(s, Medal.values()[i]) == 0) {
            return "";
        }
        Medal m = Medal.values()[i];
        return "\n<gray>Médaille suivante : " + m.colored() + " en <white>" + Scores.time(sc.target(s, m));
    }

    // ───────────────────────────── Training : contre qui ─────────────────────────────

    private void rivals(MiniGames g) {
        hub.pageTitle(TITLE_Y, "Contre qui ?");
        Scores sc = g.scores();
        side(game, stage, () -> go(View.STAGES));
        int own = sc.best(me, stage);
        Medal medal = game.floor ? null : sc.medal(stage, own);
        Color tint = rgb(stage.color);
        int texts = hub.drawn();
        if (game.floor) {
            row(0, "i_sablier", "Manches", String.valueOf(pr.rounds), tint, "<gray>1, 3 ou 5 manches.", this::turnRounds);
            row(1, "i_manette", "Adversaires", "3 bots", tint, null, null);
        } else {
            Scores.Best top = sc.record(stage);
            row(0, "i_horloge", "Ton record", own == 0 ? "<#5a6b8c>-" : Scores.time(own), tint, null, null);
            row(1, "i_trophee", "Médaille", medal == null ? "<#5a6b8c>-" : medal.colored(), medal == null ? WorldHub.OFF_TINT : rgb(medal.color), null, null);
            row(2, "i_etoile", "Serveur", top == null ? "<#5a6b8c>-" : Scores.time(top.ticks()), top == null ? WorldHub.OFF_TINT : GOLD, null, null);
        }
        if (!Double.isNaN(posterFrom)) {
            hub.appear(texts, POSTER_X, POSTER_Y - 0.35, 0, -0.05, 1, 3);
        }
        BotLevel[] levels = BotLevel.values();
        double y = game.floor ? -0.055 : 0.085;
        for (int i = 0; i < levels.length; i++) {
            BotLevel l = levels[i];
            Medal m = Medal.values()[i];
            Color c = rgb(l.color);
            double x = RIGHT + (i - 1.5) * 0.605;
            boolean won = game.floor ? sc.beaten(me, game, l) : medal != null && medal.ordinal() >= i;
            int target = game.floor ? 0 : sc.target(stage, m);
            int first = hub.drawn();
            hub.hotSprite(x, y, 0.56, 0.88, "carte", c, c, 1, false, game.floor
                    ? l.colored() + "\n<gray>Trois bots de ce niveau." + (won ? "\n<green>Déjà battus." : "")
                    : l.colored() + "\n<gray>Son fantôme court avec toi.\n<gray>Fais mieux que lui : médaille " + m.colored() + (won ? "\n<green>Déjà gagnée." : ""), () -> start(g, Rival.of(l)));
            double iy = y + 0.17;
            TextDisplay ring = hub.sprite(x, iy, 0.014, "anneau", c, 0.66);
            hub.icon(x, iy, game.floor ? new String[]{"i_feuille", "i_epee", "i_flamme", "i_crane"}[i] : "i_trophee", game.floor ? WorldMenu.WHITE : rgb(m.color), 0.19);
            if (won) {
                hub.icon(x + 0.2, y + 0.36, "i_coche", GREEN, 0.075);
            }
            hub.fitText(x, y - 0.155, 0.02, Holo.title("<" + l.color + ">" + l.label), 0.38, 0.5);
            hub.fitText(x, y - 0.26, 0.02, Holo.tech(game.floor ? "<gray>Trois bots" : target == 0 ? "<#5a6b8c>…" : "<white>" + Scores.time(target)), game.floor ? 0.18 : 0.22, 0.48);
            StringBuilder meter = new StringBuilder("<" + l.color + ">");
            for (int j = 0; j < 4; j++) {
                meter.append(j == i + 1 ? "<#3b4a69>" : "").append("//");
            }
            hub.text(x, y - 0.345, 0.02, Holo.title(meter.toString()), 0.2);
            hub.group(first, 1.045);
            hub.spin(ring, x, iy, "anneau", 0.66, i % 2 == 0 ? 24 : -24, 20);
            enter(first, x, y, i);
        }
        back(POSTER_X, "« Retour", "<gray>Choisir une autre map.", () -> go(View.STAGES));
        if (game.floor) {
            return;
        }
        // Les autres fantômes : le sien, celui du meilleur ; ou personne
        Scores.Best top = sc.record(stage);
        boolean mine = sc.hasGhost(me, stage);
        boolean best = top != null && !top.id().equals(me) && sc.hasGhost(top.id(), stage);
        double by = -0.49;
        choice(-1, by, "i_horloge", "Mon record", mine ? Scores.time(own) : "Pas encore de course", mine, mine ? "<gray>Cours contre ton propre fantôme." : "<gray>Termine une course pour enregistrer ton fantôme.",
                () -> start(g, Rival.record(me, viewer.getName())));
        choice(0, by, "i_etoile", "Record du serveur", best ? Scores.time(top.ticks()) + " · " + Text.escape(top.name()) : top != null && top.id().equals(me) ? "C'est le tien" : "Personne pour l'instant", best,
                best ? "<gray>Cours contre le fantôme de <white>" + Text.escape(top.name()) + "</white>." : "<gray>Le meilleur temps d'un autre joueur.", () -> start(g, Rival.record(top.id(), top.name())));
        choice(1, by, "i_profil", "Seul", "Sans fantôme", true, "<gray>Juste toi et le chrono.", () -> start(g, null));
    }

    private void choice(int i, double y, String icon, String name, String line, boolean on, String tip, Runnable action) {
        double x = RIGHT + i * 0.81;
        int first = hub.drawn();
        hub.hot(x, y, 0.78, 0.17, on ? WorldHub.BTN : WorldHub.DARK, on ? WorldHub.BTN_HOVER : WorldHub.DARK, on ? WorldHub.FRAME : WorldHub.LINE, tip, on ? action : null);
        hub.icon(x - 0.31, y, icon, on ? Holo.ICE : WorldHub.OFF_TINT, 0.09);
        hub.leftFit(x - 0.24, y + 0.033, 0.02, Holo.tech((on ? "<white>" : "<#7587a8>") + name), 0.2, 0.6);
        hub.leftFit(x - 0.24, y - 0.037, 0.02, Holo.tech((on ? "<gray>" : "<#5a6b8c>") + line), 0.155, 0.6);
        enter(first, x, y, 4 + i);
    }

    private void turnRounds() {
        pr.rounds = pr.rounds == 1 ? 3 : pr.rounds == 3 ? 5 : 1;
        refresh();
    }

    private void start(MiniGames g, Rival r) {
        hub.sound(Sound.BLOCK_END_PORTAL_SPAWN, 0.2f, 1.7f);
        done(g.train(viewer, stage, r, pr.rounds));
    }

    // ───────────────────────────── Les salles des autres ─────────────────────────────

    private void roomList(MiniGames g) {
        hub.pageTitle(TITLE_Y, "Salles ouvertes");
        hub.panel(-0.045, 2.9, 1.18);
        List<Party> all = new ArrayList<>(g.open(me));
        all.sort(Comparator.comparing((Party p) -> !g.invited(me, p)).thenComparing(p -> -p.members().size()));
        int pages = Math.max(1, (all.size() + ROOMS - 1) / ROOMS);
        page = Math.min(page, pages - 1);
        if (all.isEmpty()) {
            hub.icon(0, 0.1, "i_groupe", WorldHub.OFF_TINT, 0.3);
            hub.fitText(0, -0.14, 0.02, Holo.tech("<white>Aucune salle ouverte pour l'instant"), 0.28, 2.6);
            hub.fitText(0, -0.25, 0.02, Holo.tech("<gray>Choisis un jeu et une map : ta salle apparaîtra ici pour les autres."), 0.18, 2.6);
        }
        for (int i = 0; i < ROOMS && page * ROOMS + i < all.size(); i++) {
            Party p = all.get(page * ROOMS + i);
            double y = 0.42 - i * 0.165;
            boolean in = g.invited(me, p);
            Color c = rgb(p.game().color);
            int first = hub.drawn();
            hub.hot(0, y, 2.7, 0.145, WorldHub.DARK, WorldHub.DARK_HOVER, in ? GREEN : WorldHub.FRAME, "<gray>Entrer dans la salle de <white>" + Text.escape(p.ownerName()) + "</white>.", () -> done(g.join(viewer, p)));
            hub.icon(-1.25, y, p.game().icon, c, 0.1);
            hub.leftFit(-1.16, y + 0.003, 0.02, Holo.title("<" + p.game().color + ">" + p.game().label), 0.26, 0.6);
            hub.head(-0.44, y, 0.02, p.owner(), p.ownerName(), 0.1);
            hub.leftFit(-0.36, y + 0.003, 0.02, "<white>" + Text.escape(p.ownerName()) + (in ? " <#7dffa8>t'invite" : ""), 0.22, 0.75);
            hub.leftFit(0.45, y + 0.003, 0.02, Holo.tech("<gray>" + (p.stage() == null ? "Map au hasard" : p.stage().label) + (p.game().floor ? " · " + rounds(p.rounds()) : "")), 0.18, 0.62);
            hub.rightText(1.26, y + 0.003, 0.02, Holo.title("<white>" + p.members().size() + "<gray>/" + MiniGames.MAX), 0.26);
            enter(first, 0, y, i);
        }
        pager(0, -0.57, pages);
        back(0, "« Retour", "<gray>Revenir aux mini-jeux.", () -> go(View.GAMES));
    }

    private void pager(double x, double y, int pages) {
        if (pages <= 1) {
            return;
        }
        if (page > 0) {
            hub.iconButton(x - 0.24, y, 0.09, "i_gauche", null, () -> {
                page--;
                refresh();
            });
        }
        hub.text(x, y, 0.02, Holo.tech("<gray>" + (page + 1) + " / " + pages), 0.19);
        if (page < pages - 1) {
            hub.iconButton(x + 0.24, y, 0.09, "i_droite", null, () -> {
                page++;
                refresh();
            });
        }
    }

    // ───────────────────────────── Sa salle ─────────────────────────────

    private void room(MiniGames g, Party p) {
        boolean chief = p.owner().equals(me);
        game = p.game();
        training = false;
        if (view == null) {
            view = View.STAGES; // en quittant la salle, on revient au choix de la map
        }
        hub.pageTitle(TITLE_Y, chief ? "Ta salle" : "Salle de " + Text.escape(p.ownerName()));
        Color tint = rgb(p.stage() == null ? p.game().color : p.stage().color);
        Runnable map = !chief ? null : () -> {
            // La suivante, puis au hasard, puis la première
            List<Stage> all = p.game().stages();
            int i = p.stage() == null ? 0 : all.indexOf(p.stage()) + 1;
            done(g.change(viewer, i >= all.size() ? null : all.get(i), p.rounds(), p.open()));
        };
        side(p.game(), p.stage(), map);
        int texts = hub.drawn();
        int i = 0;
        if (p.game().floor) {
            row(i++, "i_sablier", "Manches", String.valueOf(p.rounds()), tint, "<gray>1, 3 ou 5 manches.", !chief ? null : () -> {
                pr.rounds = p.rounds() == 1 ? 3 : p.rounds() == 3 ? 5 : 1;
                done(g.change(viewer, p.stage(), pr.rounds, p.open()));
            });
        }
        row(i, p.open() ? "i_monde" : "i_cadenas", "Accès", p.open() ? "Ouvert à tous" : "Sur invitation", tint, p.open() ? "<gray>N'importe qui peut entrer.\n<gray>Clique pour n'accepter que tes invités." : "<gray>Seuls tes invités entrent.\n<gray>Clique pour ouvrir à tous.", !chief ? null : () -> {
            pr.open = !p.open();
            done(g.change(viewer, p.stage(), p.rounds(), pr.open));
        });
        if (!Double.isNaN(posterFrom)) {
            hub.appear(texts, POSTER_X, POSTER_Y - 0.35, 0, -0.05, 1, 3);
        }
        back(POSTER_X, "Quitter", "<gray>Sortir de la salle.", () -> {
            g.leave(viewer);
            refresh();
        });

        // Ceux qui sont là
        hub.frame(RIGHT, -0.055, 2.4, 1.16, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        List<UUID> in = p.members();
        for (int k = 0; k < MiniGames.MAX; k++) {
            double x = RIGHT + (k - 3.5) * 0.285;
            double y = 0.33;
            int first = hub.drawn();
            if (k < in.size()) {
                UUID u = in.get(k);
                boolean boss = u.equals(p.owner());
                hub.bar(x, y - 0.01, 0.26, 0.31, 0.004, "info", WorldHub.DARK, boss ? GOLD : tint);
                hub.head(x, y + 0.03, 0.02, u, p.name(u), 0.15);
                hub.fitText(x, y - 0.115, 0.02, (u.equals(me) ? "<#9edcff>" : "<white>") + Text.escape(p.name(u)), 0.16, 0.24);
                if (boss) {
                    hub.icon(x + 0.095, y + 0.105, "i_etoile", GOLD, 0.05);
                }
            } else {
                hub.bar(x, y - 0.01, 0.26, 0.31, 0.004, "info", WorldHub.PANEL, WorldHub.LINE);
                hub.icon(x, y + 0.01, "i_plus", WorldHub.LINE, 0.07);
            }
            enter(first, x, y, k / 2);
        }
        guests(g, p);

        if (chief) {
            boolean enough = in.size() >= 2;
            hub.mainButton(RIGHT, -0.755, 1.3, enough ? tint : OFF, enough ? "Lancer à " + in.size() : "En attente d'un joueur", enough ? "<gray>Tout le monde part dans la map." : "<gray>Il faut être au moins deux.\n<gray>Seul ? Va dans <white>Training</white>.", () -> done(g.launch(viewer)));
        } else {
            hub.fitText(RIGHT, -0.755, 0.02, Holo.tech("<gray>En attente de <white>" + Text.escape(p.ownerName()) + "</white>…"), 0.24, 2.2);
        }
    }

    /** Les joueurs à inviter : tout le réseau, les amis d'abord. */
    private void guests(MiniGames g, Party p) {
        Set<UUID> ids = new LinkedHashSet<>();
        Bukkit.getOnlinePlayers().stream().filter(viewer::canSee).forEach(o -> ids.add(o.getUniqueId()));
        Network net = plugin.network();
        if (net != null && net.active()) {
            ids.addAll(net.everyone());
        }
        ids.removeAll(p.members());
        Set<UUID> friends = plugin.friends() == null ? Set.of() : plugin.friends().friendIds(me);
        List<UUID> all = new ArrayList<>(ids);
        all.sort(Comparator.comparing((UUID u) -> !friends.contains(u)).thenComparing(u -> name(u).toLowerCase(Locale.ROOT)));
        int pages = Math.max(1, (all.size() + GUESTS - 1) / GUESTS);
        page = Math.min(page, pages - 1);
        hub.rect(RIGHT, 0.125, 2.2, 0.004, 0.01, WorldHub.LINE);
        hub.leftText(RIGHT - 1.1, 0.06, 0.02, Holo.tech("<#7587a8>Inviter"), 0.19);
        if (all.isEmpty()) {
            hub.icon(RIGHT, -0.13, "i_groupe", WorldHub.OFF_TINT, 0.2);
            hub.fitText(RIGHT, -0.3, 0.02, Holo.tech("<gray>Personne d'autre en ligne pour l'instant"), 0.21, 2.2);
            return;
        }
        for (int i = 0; i < GUESTS && page * GUESTS + i < all.size(); i++) {
            UUID u = all.get(page * GUESTS + i);
            double x = RIGHT + (i % 2 == 0 ? -0.56 : 0.56);
            double y = -0.06 - i / 2 * 0.155;
            boolean sent = g.invited(u, p);
            boolean away = Bukkit.getPlayer(u) == null;
            String n = Text.escape(name(u));
            int first = hub.drawn();
            hub.hot(x, y, 1.08, 0.13, sent ? WorldHub.BTN : WorldHub.DARK, sent ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER, sent ? WorldMenu.WHITE : WorldHub.FRAME,
                    sent ? "<gray>Invitation envoyée. Clique pour la renvoyer." : "<gray>Inviter " + n + "." + (away ? "\n<dark_gray>Sur le SMP : un clic l'amène ici." : ""), () -> done(g.invite(viewer, u)));
            hub.head(x - 0.45, y, 0.02, u, name(u), 0.09);
            hub.leftFit(x - 0.37, y + 0.003, 0.02, (friends.contains(u) ? "<#ff8fb8>" : "<white>") + n + (away ? " <dark_gray>SMP" : ""), 0.21, 0.72);
            hub.icon(x + 0.45, y, sent ? "i_coche" : "i_plus", sent ? GREEN : WorldHub.OFF_TINT, 0.06);
            enter(first, x, y, 2 + i / 2);
        }
        pager(RIGHT, -0.535, pages);
    }

    private String name(UUID id) {
        Player p = Bukkit.getPlayer(id);
        String n = p != null ? p.getName() : plugin.network() == null ? null : plugin.network().nameOf(id);
        return n == null ? "?" : n;
    }

    // ───────────────────────────── La map se prépare ─────────────────────────────

    private void loading(MiniGames g, Party p) {
        Stage s = p.playing();
        Color c = rgb(s.color);
        hub.pageTitle(TITLE_Y, s.game.label);
        double y = POSTER_Y;
        int first = hub.drawn();
        hub.sprite(0, y, 0.006, "affiche_" + s.key, WorldMenu.WHITE, 1);
        hub.sprite(0, y, 0.009, "cadre_on", c, 1);
        hub.fitText(0, y - 0.29, 0.02, Holo.title("<" + s.color + ">" + s.label), 0.66, 0.92);
        int part = p.percent();
        hub.fitText(0, y - 0.405, 0.02, Holo.tech("<gray>La map se prépare"), 0.19, 0.92);
        hub.rect(0, y - 0.475, 0.86, 0.03, 0.012, WorldHub.LINE);
        if (part > 0) {
            double w = 0.85 * part / 100;
            hub.rect(-0.425 + w / 2, y - 0.475, w, 0.02, 0.014, c);
        }
        hub.text(0, y - 0.53, 0.02, Holo.tech("<" + s.color + ">" + part + " %"), 0.17);
        enter(first, 0, y, 0);
        // Un anneau de chaque côté, et ceux qui partent
        for (int i = -1; i <= 1; i += 2) {
            TextDisplay ring = hub.sprite(i * 1.15, y, 0.01, "anneau", c, 0.9);
            hub.spin(ring, i * 1.15, y, "anneau", 0.9, i * 40, 10);
        }
        hub.icon(-1.15, y, s.game.icon, WorldMenu.WHITE, 0.24);
        if (s.game.floor) {
            hub.text(1.15, y + 0.03, 0.02, Holo.title("<white>" + p.rounds()), 0.9);
            hub.text(1.15, y - 0.13, 0.02, Holo.tech(p.rounds() > 1 ? "<gray>manches" : "<gray>manche"), 0.18);
        } else {
            hub.icon(1.15, y, "i_horloge", WorldMenu.WHITE, 0.24);
        }
        back(0, "Annuler", "<gray>Ne pas y aller.", () -> {
            g.leave(viewer);
            refresh();
        });
    }

    // ───────────────────────────── Le résultat ─────────────────────────────

    private void result(MiniGames g, Outcome o) {
        Outcome.Race race = o.race();
        boolean finished = race == null || race.time() > 0;
        String title = race != null ? !finished ? "Pas arrivé" : o.training() && race.rival() == 0 ? "Arrivée" : o.won() ? "Victoire" : o.training() ? "Battu" : o.place() + "e place"
                : o.won() ? "Victoire" : o.place() + "e place";
        hub.pageTitle(TITLE_Y, o.game().label);
        side(o.game(), o.stage(), null);
        Color tint = rgb(o.stage().color);
        Scores sc = g.scores();
        if (race != null) {
            int best = sc.best(me, o.stage());
            Medal m = race.medal();
            row(0, "i_horloge", "Ton temps", finished ? Scores.time(race.time()) : "<#5a6b8c>-", tint, null, null);
            row(1, "i_etoile", "Ton record", best == 0 ? "<#5a6b8c>-" : Scores.time(best), race.best() ? GOLD : tint, null, null);
            row(2, "i_trophee", "Médaille", m == null ? "<#5a6b8c>-" : m.colored(), m == null ? WorldHub.OFF_TINT : rgb(m.color), null, null);
        } else {
            row(0, "i_sablier", "Manches", String.valueOf(o.rounds()), tint, null, null);
            if (o.training() && o.rival() != null && o.rival().level() != null) {
                row(1, "i_manette", "Bots", o.rival().level().colored(), rgb(o.rival().level().color), null, null);
            }
        }

        hub.frame(RIGHT, -0.055, 2.4, 1.16, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        boolean good = o.won() && finished;
        hub.text(RIGHT, 0.4, 0.02, Holo.title((good ? "<#7dffa8>" : finished ? "<white>" : "<#ff8a96>") + title), 0.72);
        String line = line(o, race, finished);
        if (line != null) {
            hub.fitText(RIGHT, 0.265, 0.02, Holo.tech(line), 0.21, 2.2);
        }
        int n = Math.min(8, o.rows().size());
        double pitch = n > 6 ? 0.092 : 0.115;
        for (int i = 0; i < n; i++) {
            Outcome.Row r = o.rows().get(i);
            double y = 0.165 - i * pitch;
            double h = pitch - 0.014;
            boolean mine = me.equals(r.id());
            Color edge = r.place() == 1 ? GOLD : r.place() == 2 ? Color.fromRGB(0xcfd6e6) : r.place() == 3 ? Color.fromRGB(0xe0a070) : WorldHub.FRAME;
            int first = hub.drawn();
            hub.bar(RIGHT, y, 2.2, h, 0.008, "info", mine ? WorldHub.BTN : WorldHub.DARK, edge);
            hub.text(RIGHT - 1.02, y, 0.02, Holo.title("<" + hex(edge) + ">" + r.place()), 0.27);
            if (r.bot() || r.id() == null) {
                hub.icon(RIGHT - 0.89, y, "i_manette", rgb(r.color()), h * 0.7);
            } else {
                hub.head(RIGHT - 0.89, y, 0.02, r.id(), r.name(), h * 0.78);
            }
            hub.leftFit(RIGHT - 0.81, y + 0.003, 0.02, (mine ? "<#9edcff>" : r.bot() || r.id() == null ? "<gray>" : "<white>") + Text.escape(r.name()), 0.2, 1.1);
            hub.rightText(RIGHT + 1.04, y + 0.002, 0.02, Holo.tech("<white>" + r.score()), 0.19);
            enter(first, RIGHT, y, i + 1);
        }
        if (o.coins() > 0) {
            int first = hub.drawn();
            hub.fitText(RIGHT, -0.575, 0.02, Holo.title("<#ffc247>+" + o.coins()) + " <white>" + Cosmetics.COIN, 0.28, 1.4);
            enter(first, RIGHT, -0.575, n + 2);
        }
        buttons(g, o);
    }

    /** Ce que cette course a de notable. */
    private static String line(Outcome o, Outcome.Race race, boolean finished) {
        if (race == null || !finished) {
            return race == null ? null : "<gray>La course s'est terminée sans toi";
        }
        if (race.server()) {
            return "<#ffcf4d>Nouveau record du serveur !";
        }
        if (race.best()) {
            return race.before() == 0 ? "<#7dffa8>Premier temps enregistré" : "<#7dffa8>Record battu de " + Scores.gap(race.time() - race.before()).substring(1) + " s";
        }
        if (race.before() > 0) {
            return "<gray>À " + Scores.gap(race.time() - race.before()).substring(1) + " s de ton record";
        }
        return null;
    }

    private void buttons(MiniGames g, Outcome o) {
        long left = g.returnIn(me);
        boolean again = o.training() || g.of(me) != null;
        double y = -0.755;
        if (o.origin() != null) {
            String where = plugin.network() == null ? o.origin() : Text.escape(plugin.network().display(o.origin()));
            back(POSTER_X, "« " + where, "<gray>Retourner sur " + where + " maintenant.", () -> g.returnNow(viewer));
            if (left >= 0) {
                hub.fitText(POSTER_X, -0.665, 0.02, Holo.tech("<gray>Retour dans <white>" + left + " s"), 0.17, 1);
                hub.button(RIGHT - 0.62, y, 0.75, 0.11, 0.225, "Rester ici", "<gray>Ne pas repartir tout de suite.", () -> g.stay(viewer));
            }
        }
        if (again) {
            hub.mainButton(RIGHT + (o.origin() != null && left >= 0 ? 0.42 : 0), y, 1.05, rgb(o.stage().color), o.training() ? "Rejouer" : "Retour à la salle", o.training() ? "<gray>La même partie, tout de suite." : "<gray>Les autres t'y attendent pour une autre partie.", () -> done(g.again(viewer)));
        }
        if (o.origin() == null) {
            back(POSTER_X, "Continuer", o.training() ? "<gray>Choisir un autre adversaire." : "<gray>Quitter la salle et revenir au menu.", () -> {
                if (!o.training()) {
                    g.leave(viewer);
                } else {
                    training = true;
                    game = o.game();
                    stage = o.stage();
                    view = View.RIVALS;
                }
                g.dismiss(viewer);
                refresh();
            });
        }
    }
}
