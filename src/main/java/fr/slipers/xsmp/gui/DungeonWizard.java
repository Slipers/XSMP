package fr.slipers.xsmp.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.dungeon.Difficulty;
import fr.slipers.xsmp.dungeon.DungeonRun;
import fr.slipers.xsmp.dungeon.Dungeons;
import fr.slipers.xsmp.dungeon.Lair;
import fr.slipers.xsmp.dungeon.Loadout;
import fr.slipers.xsmp.dungeon.Records;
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
import java.util.stream.Collectors;

/**
 * Les étapes d'un donjon dans le menu plein écran : le lieu, les manches, la difficulté, l'équipement, puis avec qui. Sert
 * au lobby (onglet Jouer : le SMP reçoit les choix et le joueur y est envoyé) et au SMP (onglet Donjons).
 */
final class DungeonWizard {

    private static final String[] TITLES = {"", "Choisis ton donjon", "Combien de manches ?", "Quelle difficulté ?", "Quel équipement ?", "Avec qui ?"};
    private static final String[] STEPS = {"Lieu", "Manches", "Difficulté", "Équipement", "Équipe"};
    private static final int PER_PAGE = 8;
    /** Hauteur du titre, place de l'affiche choisie (à gauche) et milieu de la partie droite. */
    private static final double TITLE_Y = 0.69;
    private static final double POSTER_X = -1.21;
    private static final double POSTER_Y = -0.055;
    private static final double RIGHT = 0.575;
    private static final double SPACE = 1.2;
    private static final Color DIM = Color.fromRGB(0xb9b9c4);

    /** Les derniers choix de chacun, gardés tant que le serveur tourne. */
    private static final class Prefs {
        Lair lair;
        int rounds = -1;
        Difficulty difficulty;
        Loadout loadout;
    }

    private static final Map<UUID, Prefs> PREFS = new HashMap<>();

    private final WorldHub hub;
    private final XSMPPlugin plugin;
    private final Player viewer;
    private final Prefs pr;
    private final Set<UUID> guests = new LinkedHashSet<>();
    private int step = 1;
    private int page;
    private boolean ranking;
    /** L'écran vient de changer : ses éléments arrivent l'un après l'autre. */
    private boolean fresh = true;
    /** Où était l'affiche qu'on vient de choisir : elle glisse à gauche. */
    private double posterFrom = Double.NaN;

    DungeonWizard(WorldHub hub, XSMPPlugin plugin, Player viewer) {
        this.hub = hub;
        this.plugin = plugin;
        this.viewer = viewer;
        this.pr = PREFS.computeIfAbsent(viewer.getUniqueId(), k -> new Prefs());
    }

    /** {@code exit} : le bouton Retour de la première étape (null : pas de bouton). */
    void draw(Runnable exit) {
        if (ranking) {
            hub.pageTitle(TITLE_Y, "Explorateurs");
            ranking();
            back(0, "<gray>Revenir aux donjons.", () -> {
                ranking = false;
                go(step);
            });
        } else {
            hub.pageTitle(TITLE_Y, TITLES[step]);
            if (step > 1) {
                mission();
                stepper();
            }
            switch (step) {
                case 1 -> lairs(exit);
                case 2 -> rounds();
                case 3 -> difficulties();
                case 4 -> loadouts();
                default -> team();
            }
        }
        fresh = false;
        posterFrom = Double.NaN;
    }

    private void back(double x, String tip, Runnable action) {
        hub.button(x, -0.755, 0.46, 0.11, 0.225, "« Retour", tip, action);
    }

    private void refresh() {
        hub.pickSound();
        hub.render();
    }

    /** Va à cet écran, avec son entrée animée. */
    private void go(int to) {
        step = to;
        fresh = true;
        hub.sound(Sound.ENTITY_BREEZE_SLIDE, 0.1f, 1.9f);
        refresh();
    }

    private void next() {
        int to = step + 1;
        if (to == 4 && !lent()) { // pas de classes prêtées : chacun vient avec ses affaires
            pr.loadout = Loadout.PERSO;
            to = 5;
        }
        go(to);
    }

    private void previous() {
        go(step == 5 && !lent() ? 3 : step - 1);
    }

    private boolean lent() {
        return Loadout.offered(plugin.getConfig());
    }

    /** L'entrée d'un élément dessiné depuis {@code first} : il monte en fondu, un peu après le précédent. */
    private void enter(int first, double x, double y, int i) {
        if (fresh) {
            hub.appear(first, x, y, 0, -0.1, 0.94, i);
        }
    }

    private static String rounds(int n) {
        return n <= 0 ? "Sans fin" : n + " manches";
    }

    private static Color rgb(String hex) {
        return Color.fromRGB(Integer.parseInt(hex.substring(1), 16));
    }

    private Records records() {
        Dungeons d = plugin.dungeons();
        return d == null ? null : d.records();
    }

    // ───────────────────────────── Cadre commun ─────────────────────────────

    /** L'affiche d'un lieu et son nom ; {@code lit} : en pleine lumière. */
    private void poster(Lair l, double x, double y, boolean lit) {
        hub.sprite(x, y, 0.006, "affiche_" + l.key(), lit ? WorldMenu.WHITE : DIM, 1);
        hub.sprite(x, y, 0.009, "cadre", l.rgb(), 1);
    }

    /** À gauche, le donjon choisi et ce qui est déjà réglé (un clic y retourne). */
    private void mission() {
        Lair l = pr.lair;
        double x = POSTER_X;
        double y = POSTER_Y;
        int first = hub.drawn();
        poster(l, x, y, true);
        if (!Double.isNaN(posterFrom)) {
            hub.glideSince(first, x, y, new double[]{posterFrom, y, 1});
        }
        hub.hotArea(x, y + 0.2, 1.05, 0.7, null, "<gray>Changer de donjon.", () -> go(1));
        int texts = hub.drawn();
        hub.fitText(x, y - 0.19, 0.02, Holo.title("<" + l.color + ">" + l.shortLabel), 0.5, 0.98);
        String[] icons = {"i_sablier", pr.difficulty == null ? "i_crane" : icon(pr.difficulty), pr.loadout == null ? "i_sac" : icon(pr.loadout)};
        String[] values = {step > 2 ? "<white>" + rounds(pr.rounds) : null, step > 3 ? pr.difficulty.colored() : null, step > 4 ? pr.loadout.colored() : null};
        String[] names = {"Manches", "Difficulté", "Équipement"};
        int rows = lent() ? 3 : 2;
        for (int i = 0; i < rows; i++) {
            double ry = y - 0.31 - (i + (3 - rows) / 2.0) * 0.092;
            int to = i + 2;
            boolean set = values[i] != null;
            if (set) {
                hub.hot(x, ry, 0.94, 0.08, WorldHub.DARK, WorldHub.DARK_HOVER, WorldHub.FRAME, "<gray>Changer.", () -> go(to));
            }
            hub.icon(x - 0.405, ry, icons[i], set ? l.rgb() : WorldHub.OFF_TINT, 0.055);
            hub.leftText(x - 0.35, ry + 0.001, 0.02, Holo.tech((set ? "<gray>" : "<#5a6b8c>") + names[i]), 0.17);
            hub.rightText(x + 0.42, ry + 0.001, 0.02, Holo.tech(set ? values[i] : "<#5a6b8c>-"), 0.18);
        }
        if (!Double.isNaN(posterFrom)) {
            hub.appear(texts, x, y - 0.35, 0, -0.05, 1, 3);
        }
        back(x, "<gray>Étape précédente.", this::previous);
    }

    /** Les étapes (quatre sans classes prêtées), au-dessus des choix : un clic retourne à une étape déjà passée. */
    private void stepper() {
        double y = 0.475;
        int[] shown = lent() ? new int[]{1, 2, 3, 4, 5} : new int[]{1, 2, 3, 5};
        double gap = 0.44 * 4 / (shown.length - 1);
        hub.bar(RIGHT, y - 0.025, 2.38, 0.2, 0.003, "info", WorldHub.PANEL, null);
        for (int i = 0; i < shown.length; i++) {
            int n = shown[i];
            String label = STEPS[n - 1];
            double x = RIGHT + (i - (shown.length - 1) / 2.0) * gap;
            if (i > 0) {
                hub.rect(x - gap / 2, y, gap - 0.13, 0.006, 0.01, n <= step ? pr.lair.rgb() : WorldHub.LINE);
            }
            boolean done = n < step;
            hub.sprite(x, y, 0.012, done ? "pas_fait" : n == step ? "pas_ici" : "pas_apres", n <= step ? pr.lair.rgb() : WorldHub.OFF_TINT, 1);
            hub.text(x, y - 0.075, 0.02, Holo.tech((n == step ? "<white>" : done ? "<gray>" : "<#5a6b8c>") + label), 0.15);
            if (done) {
                hub.hotArea(x, y - 0.02, gap - 0.06, 0.16, null, "<gray>Revenir à : <white>" + label.toLowerCase(Locale.FRENCH) + "</white>.", () -> go(n));
            }
        }
    }

    /** Une carte de choix : {@code i} sur 4, son icône dans un anneau qui tourne ; {@code level} : sa jauge, sur 4 (0 : aucune). */
    private void card(int i, String icon, Color color, String name, String line, int level, String tip, boolean chosen, Runnable action) {
        double x = RIGHT + (i - 1.5) * 0.605;
        double y = -0.185;
        int first = hub.drawn();
        hub.hotSprite(x, y, 0.56, 0.88, "carte", color, color, 1, chosen, tip, action);
        double iy = y + 0.17;
        TextDisplay ring = hub.sprite(x, iy, 0.014, "anneau", color, 0.66);
        if (icon.startsWith("i_")) {
            hub.icon(x, iy, icon, WorldMenu.WHITE, 0.19);
        } else {
            hub.text(x - 0.012, iy + 0.004, 0.022, Holo.title("<white>" + icon), icon.length() > 1 ? 1.0 : 1.15);
        }
        hub.fitText(x, y - 0.155, 0.02, Holo.title("<#" + hex(color) + ">" + name), 0.38, 0.5);
        hub.fitText(x, y - 0.26, 0.02, Holo.tech("<gray>" + line), 0.18, 0.48);
        if (level > 0) {
            StringBuilder meter = new StringBuilder("<#" + hex(color) + ">");
            for (int j = 1; j <= 4; j++) {
                meter.append(j == level + 1 ? "<#3b4a69>" : "").append("//");
            }
            hub.text(x, y - 0.345, 0.02, Holo.title(meter.toString()), 0.2);
        }
        hub.group(first, 1.045);
        hub.spin(ring, x, iy, "anneau", 0.66, i % 2 == 0 ? 24 : -24, 20);
        enter(first, x, y, i);
    }

    private static String hex(Color c) {
        return String.format("%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static String icon(Difficulty d) {
        return switch (d) {
            case FACILE -> "i_feuille";
            case NORMAL -> "i_epee";
            case DIFFICILE -> "i_flamme";
            case CAUCHEMAR -> "i_crane";
        };
    }

    private static String icon(Loadout l) {
        return switch (l) {
            case PERSO -> "i_sac";
            case CHEVALIER -> "i_bouclier";
            case RODEUR -> "i_arc";
            case MAGE -> "i_baton";
        };
    }

    // ───────────────────────────── Étapes ─────────────────────────────

    private void lairs(Runnable exit) {
        Lair[] all = Lair.OPEN.toArray(new Lair[0]);
        for (int i = 0; i < all.length; i++) {
            Lair l = all[i];
            double x = (i - (all.length - 1) / 2.0) * -POSTER_X;
            double y = POSTER_Y;
            int first = hub.drawn();
            String art = "affiche_" + l.key();
            TextDisplay image = hub.sprite(x, y, 0.006, art, DIM, 1);
            TextDisplay edge = hub.sprite(x, y, 0.009, "cadre", l.rgb(), 1);
            hub.fitText(x, y - 0.33, 0.02, Holo.title("<" + l.color + ">" + l.shortLabel), 0.68, 0.9);
            hub.fitText(x, y - 0.46, 0.02, Holo.tech("<gray>" + l.label.substring(l.label.indexOf(l.shortLabel) + l.shortLabel.length()).trim()), 0.22, 0.98);
            hub.fitText(x, y - 0.535, 0.02, Holo.tech("<#7587a8>" + l.beasts.stream().map(b -> b.label).collect(Collectors.joining(" · "))), 0.14, 0.86);
            hub.leftText(x - 0.45, y + 0.535, 0.02, Holo.tech("<" + l.color + ">0" + (i + 1)), 0.24);
            hub.hotArea(x, y, 1.05, 1.16, on -> {
                hub.retint(image, art, on ? WorldMenu.WHITE : DIM);
                hub.retint(edge, on ? "cadre_on" : "cadre", l.rgb());
            }, l.colored() + "\n<gray>" + l.description + " <dark_gray>·</dark_gray> Boss : Arpenteur Spectral", () -> {
                pr.lair = l;
                posterFrom = x;
                next();
            });
            hub.group(first, 1.03);
            enter(first, x, y, i * 2);
        }
        if (exit != null) {
            back(0, "<gray>Revenir au choix du mode.", exit);
        }
        if (records() != null) { // au SMP
            // Classement, Recettes, Armure de Doom, Musée : une rangée centrée, à intervalles égaux
            hub.button(-1.22, -0.755, 0.6, 0.11, 0.225, "Classement", "<gray>Les meilleurs explorateurs du serveur.", () -> {
                ranking = true;
                go(step);
            });
            hub.button(-0.54, -0.755, 0.6, 0.11, 0.225, "Recettes", "<gray>Ce qui se fabrique avec le butin des donjons.", hub::startRecipes);
            hub.mainButton(0.3, -0.755, 1.0, Color.fromRGB(0x3dff8e), "Armure de Doom", "<gray>Une armure d'un autre monde, à reconstruire morceau par morceau.", hub::startDoom);
            hub.button(1.12, -0.755, 0.6, 0.11, 0.225, "Musée", "<gray>Le nom des premiers à avoir trouvé chaque objet rare.\n<white>" + plugin.museum().foundCount() + "</white> <gray>sur " + plugin.museum().size() + " découverts.", () -> {
                plugin.worldMenus().forceClose(viewer);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    String no = viewer.isOnline() ? plugin.dungeons().halls().visit(viewer, fr.slipers.xsmp.dungeon.Halls.Hall.MUSEUM) : null;
                    if (no != null) {
                        Text.send(viewer, "<prefix><red>" + no);
                    }
                }, 6L);
            });
        }
    }

    private void rounds() {
        int[] options = {5, 10, 15, 0};
        String[] below = {"Environ 8 min", "Environ 15 min", "Environ 22 min", "Jusqu'à la chute"};
        String[] tips = {"<gray>Une visite rapide : 4 manches, puis le boss.", "<gray>Neuf manches, puis le boss.", "<gray>Quatorze manches, puis un boss bien plus solide.",
                "<gray>Le boss toutes les 5 manches, de plus en plus fort.\n<gray>Après chaque boss : rentrer avec ton butin, ou continuer."};
        for (int i = 0; i < options.length; i++) {
            int n = options[i];
            card(i, n == 0 ? "i_infini" : String.valueOf(n), pr.lair.rgb(), n == 0 ? "Sans fin" : "Manches", below[i], i + 1, tips[i], pr.rounds == n, () -> {
                pr.rounds = n;
                next();
            });
        }
    }

    private void difficulties() {
        Difficulty[] all = Difficulty.values();
        String[] tips = {"<gray>Pour découvrir. <dark_gray>Butin réduit.", "<gray>Une bonne armure en fer ou en diamant suffit.", "<gray>Diamant enchanté conseillé. <gold>Meilleur butin.",
                "<gray>Netherite, potions et amis conseillés.\n<gold>Le meilleur butin du serveur."};
        for (int i = 0; i < all.length; i++) {
            Difficulty d = all[i];
            Records r = records();
            Records.Best b = r == null ? null : r.best(new DungeonRun.Settings(pr.lair, pr.rounds, d, Loadout.PERSO));
            card(i, icon(d), rgb(d.color), d.label, "Butin ×" + String.format(Locale.FRANCE, "%.1f", d.loot()), i + 1, tips[i]
                    + (lent() ? "" : "\n<dark_gray>Avec tes affaires : ce qui s'use est réparé à la sortie.")
                    + (b == null ? "" : "\n<gray>Record : <white>" + (pr.rounds == 0 ? "manche " + b.value() : Records.time(b.value())) + "</white> <dark_gray>(" + Text.escape(b.names()) + ")"),
                    pr.difficulty == d, () -> {
                        pr.difficulty = d;
                        next();
                    });
        }
    }

    private void loadouts() {
        Loadout[] all = Loadout.values();
        for (int i = 0; i < all.length; i++) {
            Loadout l = all[i];
            int fee = l.fee(pr.difficulty, plugin.getConfig());
            card(i, icon(l), rgb(l.color), l == Loadout.PERSO ? "Le mien" : l.label, fee > 0 ? "<aqua>" + fee + " diamants" : l.lent() ? "Classe prêtée" : "Tes affaires", 0,
                    "<gray>" + l.description + (l.lent() ? "\n<gray>" + (fee > 0 ? "Coûte <aqua>" + fee + " diamants</aqua>, pris à l'entrée. " : "") + "Ton inventaire est mis de côté et rendu à la sortie."
                            : "\n<gray>Ce qui s'use est réparé à la sortie. Tu ne perds rien si tu tombes à zéro cœur."), pr.loadout == l, () -> {
                        if (records() != null && Loadout.diamonds(viewer) < fee) { // au SMP : on voit son sac
                            hub.bar("Il te faut " + fee + " diamants pour cette classe.");
                            return;
                        }
                        pr.loadout = l;
                        next();
                    });
        }
    }

    /** Les joueurs qu'on peut inviter : tout le réseau au lobby, ceux du serveur au SMP ; les amis d'abord. */
    private List<UUID> candidates() {
        Set<UUID> ids = new LinkedHashSet<>();
        Bukkit.getOnlinePlayers().stream().filter(viewer::canSee).forEach(p -> ids.add(p.getUniqueId()));
        Network net = plugin.network();
        if (net != null && net.active()) {
            ids.addAll(net.everyone());
        }
        ids.remove(viewer.getUniqueId());
        Set<UUID> friends = friends();
        List<UUID> list = new ArrayList<>(ids);
        list.sort(Comparator.comparing((UUID u) -> !friends.contains(u)).thenComparing(u -> name(u).toLowerCase(Locale.ROOT)));
        return list;
    }

    private Set<UUID> friends() {
        return plugin.friends() == null ? Set.of() : plugin.friends().friendIds(viewer.getUniqueId());
    }

    private String name(UUID id) {
        Player p = Bukkit.getPlayer(id);
        String n = p != null ? p.getName() : plugin.network() == null ? null : plugin.network().nameOf(id);
        return n == null ? "?" : n;
    }

    private void team() {
        List<UUID> all = candidates();
        guests.retainAll(all);
        Set<UUID> friends = friends();
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.min(page, pages - 1);
        int max = Math.max(1, plugin.getConfig().getInt("donjons.joueurs-max", 5)) - 1;
        hub.frame(RIGHT, -0.085, 2.4, 0.86, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        if (all.isEmpty()) {
            hub.icon(RIGHT, 0.06, "i_groupe", WorldHub.OFF_TINT, 0.26);
            hub.fitText(RIGHT, -0.15, 0.02, Holo.tech("<white>Personne d'autre en ligne"), 0.26, 2.2);
            hub.fitText(RIGHT, -0.25, 0.02, "<gray>Tu peux y aller seul : tu te relèves une fois tout seul.", 0.2, 2.2);
        }
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < all.size(); i++) {
            UUID u = all.get(page * PER_PAGE + i);
            double x = RIGHT + (i % 2 == 0 ? -0.58 : 0.58);
            double y = 0.225 - i / 2 * 0.158;
            boolean on = guests.contains(u);
            String n = Text.escape(name(u));
            int first = hub.drawn();
            hub.hot(x, y, 1.1, 0.13, on ? WorldHub.BTN : WorldHub.DARK, on ? WorldHub.BTN_HOVER : WorldHub.DARK_HOVER, on ? WorldMenu.WHITE : WorldHub.FRAME,
                    on ? "<gray>Ne plus inviter " + n + "." : "<gray>Inviter " + n + ".", () -> {
                        if (!guests.remove(u)) {
                            if (guests.size() >= max) {
                                hub.bar((max + 1) + " joueurs au plus par donjon.");
                                return;
                            }
                            guests.add(u);
                        }
                        refresh();
                    });
            hub.head(x - 0.46, y, 0.02, u, name(u), 0.09);
            hub.fitText(x, y + 0.003, 0.02, (friends.contains(u) ? "<#ff8fb8>" : "<white>") + n, 0.23, 0.7);
            hub.icon(x + 0.46, y, on ? "i_coche" : "i_plus", on ? Holo.PINK : WorldHub.OFF_TINT, 0.06);
            enter(first, x, y, i / 2);
        }
        double py = -0.435;
        if (pages > 1) {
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
        hub.mainButton(RIGHT, -0.68, 1.3, pr.lair.rgb(), guests.isEmpty() ? "Entrer seul" : "Entrer à " + (guests.size() + 1),
                guests.isEmpty() ? "<gray>Tu pourras encore inviter à l'entrée : <white>/donjon inviter" : "<gray>Ils reçoivent une invitation à cliquer.\n<gray>À l'entrée, touche l'autel quand tout le monde est là.", this::launch);
    }

    // ───────────────────────────── Départ ─────────────────────────────

    private void launch() {
        hub.sound(Sound.BLOCK_END_PORTAL_SPAWN, 0.25f, 1.6f);
        Dungeons d = plugin.dungeons();
        if (d != null) {
            DungeonRun.Settings s = new DungeonRun.Settings(pr.lair, pr.rounds, pr.difficulty, pr.loadout);
            List<UUID> with = List.copyOf(guests);
            String no = d.create(viewer, s, with); // le menu passe au noir, puis l'écran de chargement prend la suite
            if (no != null) {
                hub.bar(no);
            }
            return;
        }
        Network net = plugin.network();
        Network.ServerEntry smp = net == null ? null : net.servers().stream().filter(s -> !s.lobby()).findFirst().orElse(null);
        if (smp == null || !smp.up()) {
            hub.bar("Le SMP ne répond pas pour le moment.");
            return;
        }
        JsonObject b = new JsonObject();
        b.addProperty("id", viewer.getUniqueId().toString());
        b.addProperty("lieu", pr.lair.key());
        b.addProperty("manches", pr.rounds);
        b.addProperty("difficulte", pr.difficulty.key());
        b.addProperty("equipement", pr.loadout.key());
        JsonArray who = new JsonArray();
        guests.forEach(u -> who.add(u.toString()));
        b.add("invites", who);
        net.toServer(smp.name(), "donjon-creer", b, true);
        net.connect(viewer, smp.name());
    }

    // ───────────────────────────── Classement ─────────────────────────────

    private void ranking() {
        hub.frame(0, -0.055, 2.7, 1.2, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        List<Records.Row> rows = records() == null ? List.of() : records().top().stream().filter(r -> r.wins() > 0).toList();
        if (rows.isEmpty()) {
            hub.icon(0, 0.08, "i_trophee", WorldHub.OFF_TINT, 0.3);
            hub.fitText(0, -0.16, 0.02, Holo.tech("<white>Personne n'a encore battu un donjon"), 0.26, 2.4);
            return;
        }
        double[] cols = {-1.14, 0.42, 1.0};
        hub.leftText(-0.92, 0.45, 0.02, Holo.tech("<dark_gray>Joueur"), 0.17);
        hub.text(cols[1], 0.45, 0.02, Holo.tech("<dark_gray>Victoires"), 0.17);
        hub.text(cols[2], 0.45, 0.02, Holo.tech("<dark_gray>Créatures"), 0.17);
        for (int i = 0; i < Math.min(8, rows.size()); i++) {
            Records.Row r = rows.get(i);
            double y = 0.345 - i * 0.122;
            Color tint = i == 0 ? Color.fromRGB(0xffd35c) : i == 1 ? Color.fromRGB(0xcfd6e6) : i == 2 ? Color.fromRGB(0xe0a070) : WorldHub.FRAME;
            String c = i < 3 ? "<#" + hex(tint) + ">" : "<gray>";
            int first = hub.drawn();
            hub.bar(0, y, 2.5, 0.105, 0.008, "info", WorldHub.DARK, tint);
            hub.text(cols[0], y, 0.02, Holo.title(c + (i + 1)), 0.32);
            hub.leftText(-0.92, y + 0.003, 0.02, "<white>" + Text.escape(r.name()), 0.23);
            hub.text(cols[1], y, 0.02, Holo.title(c + r.wins()), 0.3);
            hub.text(cols[2], y, 0.02, Holo.tech("<gray>" + r.kills()), 0.22);
            enter(first, 0, y, i / 2);
        }
    }
}
