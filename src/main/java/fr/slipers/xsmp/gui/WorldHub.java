package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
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
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.IntConsumer;

/**
 * Prototype du menu plein écran, dans l'esprit des menus de hub : une barre sombre en haut (onglets, profil), des
 * colonnes titrées et des boutons gris façon Minecraft sur le monde, rien d'autre.
 */
final class WorldHub extends WorldMenu {

    enum Tab {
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
    private static final Color BAR = Color.fromARGB(205, 18, 18, 20);
    private static final Color FRAME = Color.fromARGB(255, 0, 0, 0);
    private static final Color BTN = Color.fromARGB(255, 112, 112, 112);
    private static final Color BTN_HOVER = Color.fromARGB(255, 124, 124, 124);
    private static final Color BTN_LIGHT = Color.fromARGB(255, 165, 165, 165);
    private static final Color BTN_DARK = Color.fromARGB(255, 78, 78, 78);
    private static final Color DARK = Color.fromARGB(235, 28, 28, 28);
    private static final Color DARK_HOVER = Color.fromARGB(240, 44, 44, 44);
    private static final Color SEPARATOR = Color.fromARGB(90, 255, 255, 255);
    private static final Color TAB_HOVER = Color.fromARGB(40, 255, 255, 255);

    private static final double LABEL = 0.24;
    private static final double HEADER = 0.3;
    private static final double BH = 0.1;

    private Tab tab;
    /** Onglet Amis : l'ami choisi, la page de la liste, « Retirer » en attente de confirmation. */
    private UUID friend;
    private int friendPage;
    private boolean confirmRemove;
    /** Onglet Inventaires : le profil choisi, « Supprimer » en attente de confirmation. */
    private String profileId;
    private boolean confirmDelete;

    WorldHub(XSMPPlugin plugin, Player viewer, NamespacedKey tag, Location eye, double room, double size, double speed,
             boolean calibrate, Tab tab) {
        super(plugin, viewer, tag, eye, room, size, speed, calibrate);
        this.tab = tabs().contains(tab) ? tab : Tab.PROFILE;
    }

    void show(Tab t) {
        if (tabs().contains(t) && t != tab) {
            stopTyping();
            creating = false;
            tab = t;
            viewer.playSound(viewer.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.5f, 1.2f);
            render();
        }
    }

    private List<Tab> tabs() {
        List<Tab> list = new ArrayList<>(List.of(Tab.values()));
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
        List<Tab> list = tabs();
        show(list.get(Math.floorMod(list.indexOf(tab) + direction, list.size())));
    }

    @Override
    protected void draw() {
        topBar();
        switch (tab) {
            case PROFILE -> profile();
            case FRIENDS -> friends();
            case INVENTORIES -> inventories();
            case CHRISTMAS -> christmas();
            case SETTINGS -> settings();
        }
        tipLine(0, -0.94, 0.21, HINT);
    }

    private static final String HINT = "<gray>Accroupis-toi pour fermer   <dark_gray>·</dark_gray>   <gray>Molette : changer d'onglet";

    // ───────────────────────────── Éléments ─────────────────────────────

    /** Bouton gris façon Minecraft (cadre blanc au survol). Renvoie son texte, pour le changer sans tout redessiner. */
    private TextDisplay button(double x, double y, double w, String label, String tip, Runnable action) {
        hot(x, y, w, BH, BTN, BTN_HOVER, FRAME, tip, action);
        double e = BH * 0.08;
        rect(x, y + BH / 2 - e / 2, w, e, 0.012, BTN_LIGHT);
        rect(x, y - BH / 2 + e, w, 2 * e, 0.012, BTN_DARK);
        return fitText(x, y + 0.003, 0.02, "<white>" + label, LABEL, w - 0.06);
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

    private void header(double x, double y, String label) {
        text(x, y, 0.02, "<white><bold>" + label, HEADER);
    }

    private void separator(double x, double top, double bottom) {
        rect(x, (top + bottom) / 2, 0.006, top - bottom, 0.002, SEPARATOR);
    }

    // ───────────────────────────── Barre du haut ─────────────────────────────

    private void topBar() {
        double y = 0.93;
        rect(0, y, WIDTH, 0.24, 0.002, BAR);
        text(-WIDTH / 2 + 0.3, y, 0.02, "<white><bold>XSMP", 0.3);

        List<Tab> list = tabs();
        boolean many = list.size() > 4;
        double step = many ? 0.5 : 0.62;
        double shift = many ? -0.1 : 0;
        for (int i = 0; i < list.size(); i++) {
            Tab t = list.get(i);
            double x = shift + (i - (list.size() - 1) / 2.0) * step;
            double w = textWidth(t.label, 0.27);
            hot(x, y, w + 0.18, 0.2, CLEAR, TAB_HOVER, null, null, () -> show(t));
            text(x, y + 0.006, 0.02, "<white>" + t.label, 0.27);
            if (t == tab) {
                rect(x, y - 0.065, w + 0.04, 0.012, 0.015, WHITE);
            }
        }

        double right = WIDTH / 2 - 0.12;
        head(right - 0.06, y, 0.02, viewer, 0.15);
        String me = "<white>" + Text.escape(viewer.getName());
        rightText(right - 0.18, y + 0.028, 0.02, me, fit(me, 0.24, 0.42));
        rightText(right - 0.18, y - 0.04, 0.02, "<green>En ligne", 0.2);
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
        double col = 1.24;
        double cw = 1.06;
        List<UUID> list = f.friends(viewer);
        if (friend != null && !list.contains(friend)) {
            friend = null;
            confirmRemove = false;
        }
        if (friend == null && !list.isEmpty()) {
            friend = list.getFirst();
        }
        separator(-col / 2, 0.69, -0.47);
        separator(col / 2, 0.69, -0.47);

        // Mes amis (en ligne d'abord)
        header(-col, 0.62, "Mes amis (" + list.size() + ")");
        if (list.isEmpty()) {
            fitText(-col, 0.4, 0.02, "<gray>Pas encore d'amis.", 0.22, cw);
            fitText(-col, 0.3, 0.02, "<gray>Ajoute-en à droite →", 0.22, cw);
        }
        int pages = Math.max(1, (list.size() + FRIEND_ROWS - 1) / FRIEND_ROWS);
        friendPage = Math.min(friendPage, pages - 1);
        int from = friendPage * FRIEND_ROWS;
        for (int i = 0; i < FRIEND_ROWS && from + i < list.size(); i++) {
            UUID u = list.get(from + i);
            double y = 0.46 - i * 0.13;
            boolean picked = u.equals(friend);
            String name = f.nameOf(u);
            boolean online = f.online(viewer, u) != null;
            hot(-col, y, cw, BH, picked ? BTN : DARK, picked ? BTN_HOVER : DARK_HOVER, FRAME,
                    f.status(viewer, u) + "\n<gray>Clique pour voir ce que tu peux faire avec " + Text.escape(name) + ".", () -> {
                        friend = u;
                        confirmRemove = false;
                        pickSound();
                        render();
                    });
            head(-col - cw / 2 + 0.09, y, 0.02, u, name, 0.07);
            fitText(-col + 0.04, y + 0.003, 0.02, (online ? "<green>● " : "<dark_gray>● ") + "<white>" + Text.escape(name), LABEL, cw - 0.32);
        }
        if (pages > 1) {
            double py = 0.46 - FRIEND_ROWS * 0.13;
            if (friendPage > 0) {
                button(-col - 0.38, py, 0.24, "◀", null, () -> {
                    friendPage--;
                    render();
                });
            }
            text(-col, py, 0.02, "<gray>" + (friendPage + 1) + " / " + pages, 0.22);
            if (friendPage < pages - 1) {
                button(-col + 0.38, py, 0.24, "▶", null, () -> {
                    friendPage++;
                    render();
                });
            }
        }

        // L'ami choisi
        if (friend == null) {
            header(0, 0.62, "Ami");
            fitText(0, 0.4, 0.02, "<gray>Ici : boussole, paix, message,", 0.22, cw);
            fitText(0, 0.3, 0.02, "<gray>stats de l'ami choisi à gauche.", 0.22, cw);
        } else {
            friendActions(f, friend, cw);
        }

        // Demandes reçues
        List<UUID> incoming = f.incoming(viewer.getUniqueId());
        header(col, 0.62, "Demandes" + (incoming.isEmpty() ? "" : " (" + incoming.size() + ")"));
        if (incoming.isEmpty()) {
            fitText(col, 0.46, 0.02, "<gray>Aucune demande", 0.22, cw);
        }
        for (int i = 0; i < Math.min(3, incoming.size()); i++) {
            UUID u = incoming.get(i);
            String n = Text.escape(f.nameOf(u));
            double y = 0.46 - i * 0.13;
            stat(col - 0.17, y, 0.7, "<white>" + n);
            button(col + 0.29, y, 0.15, "<green>✔", "<gray>Accepter " + n, () -> {
                bar(f.accept(viewer, u));
                render();
            });
            button(col + 0.46, y, 0.15, "<red>✖", "<gray>Refuser " + n, () -> {
                bar(f.deny(viewer, u));
                render();
            });
        }
        if (incoming.size() > 3) {
            text(col, 0.1, 0.02, "<gray>+ " + (incoming.size() - 3) + " autres : <white>/ami liste", 0.18);
        }

        // Ajouter un joueur en ligne
        header(col, -0.01, "Ajouter un ami");
        List<Player> others = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) {
            UUID u = o.getUniqueId();
            if (o != viewer && f.online(viewer, u) != null && !f.areFriends(viewer.getUniqueId(), u) && !incoming.contains(u)) {
                others.add(o);
            }
        }
        others.sort(Comparator.comparing(o -> o.getName().toLowerCase(Locale.ROOT)));
        if (others.isEmpty()) {
            fitText(col, -0.16, 0.02, "<gray>Personne d'autre en ligne", 0.22, cw);
        }
        for (int i = 0; i < Math.min(3, others.size()); i++) {
            Player o = others.get(i);
            UUID u = o.getUniqueId();
            String n = Text.escape(o.getName());
            boolean sent = f.requested(viewer.getUniqueId(), u);
            button(col, -0.16 - i * 0.13, cw, sent ? "<gray>Demande envoyée à " + n : "+ " + n,
                    sent ? "<gray>Clique pour annuler ta demande." : "<gray>Envoie une demande d'ami à " + n + ".", () -> {
                        if (f.requested(viewer.getUniqueId(), u)) {
                            bar(f.remove(viewer, u));
                        } else {
                            bar(f.request(viewer, o));
                        }
                        render();
                    });
        }
        if (others.size() > 3) {
            text(col, -0.55, 0.02, "<gray>Les autres : <white>/ami ajouter " + Text.escape("<pseudo>"), 0.18);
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

    private void friendActions(Friends f, UUID u, double cw) {
        String name = f.nameOf(u);
        String n = Text.escape(name);
        boolean online = f.online(viewer, u) != null;
        header(0, 0.62, n);
        head(0, 0.42, 0.02, u, name, 0.17);
        fitText(0, 0.27, 0.02, f.status(viewer, u), 0.21, cw);

        boolean following = u.equals(f.following(viewer));
        boolean allowed = f.option(u, Friends.Option.COMPASS);
        button(0, 0.12, cw, "Boussole : " + (following ? "Oui" : "Non"),
                "<gray>Une barre en haut de l'écran t'indique sa direction et sa distance.\n"
                        + (allowed ? "<green>" + n + " l'autorise." : "<yellow>" + n + " ne l'autorise pas encore : on le lui demandera."), () -> {
                    if (u.equals(f.following(viewer))) {
                        f.stopFollowing(viewer, true);
                    } else {
                        bar(f.follow(viewer, u));
                    }
                    render();
                });
        TextDisplay[] peace = new TextDisplay[1];
        peace[0] = button(0, -0.01, cw, peaceLabel(f.peace(viewer.getUniqueId(), u)),
                "<gray>Oui : vos coups (épée, flèches, potions) ne se touchent plus.\n<gray>" + n + " est prévenu quand tu changes ce réglage.", () -> {
                    boolean now = f.togglePeace(viewer, u);
                    retext(peace[0], "<white>" + peaceLabel(now));
                });
        double y = -0.14;
        if (online) {
            button(0, y, cw, "Écrire un message", "<gray>Ferme le menu et prépare le message dans le chat.", () -> {
                plugin.worldMenus().close(viewer);
                Text.send(viewer, "<prefix><click:suggest_command:'/msg " + n + " '><hover:show_text:'<gray>Clique, puis écris ton message'>"
                        + "<#c8a2ff>[Écrire à " + n + "]</#c8a2ff></hover></click>");
            });
            y -= 0.13;
        }
        button(0, y, cw, "Ses statistiques", "<gray>Ferme le menu et affiche ses stats dans le chat.", () -> {
            plugin.worldMenus().close(viewer);
            viewer.performCommand("stats " + name);
        });
        y -= 0.13;
        TextDisplay[] remove = new TextDisplay[1];
        remove[0] = button(0, y, cw, confirmRemove ? "<red>Sûr ? Clique encore" : "Retirer de mes amis",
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
    private void bar(String error) {
        if (error != null) {
            viewer.sendActionBar(Text.mm("<yellow>" + Text.escape(error)));
            viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.5f, 1.0f);
        }
    }

    private void pickSound() {
        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.3f, 1.4f);
    }

    // ───────────────────────────── Onglet Inventaires ─────────────────────────────

    private static final Color FIELD = Color.fromARGB(245, 12, 12, 12);
    private static final Color FIELD_HOVER = Color.fromARGB(245, 30, 30, 30);

    /** Champ de saisie en cours dans l'onglet Inventaires. */
    private enum Typing { NONE, RENAME, CREATE }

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
                viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.5f, 1.0f);
            } else {
                viewer.sendActionBar(Text.mm("<green>Profil renommé en « " + Text.escape(text.strip()) + " »."));
                viewer.playSound(viewer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.4f);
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
                    viewer.playSound(viewer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.4f);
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
                viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.5f, 1.0f);
                render();
                return;
            }
            Material icon = viewer.getInventory().getItemInMainHand().getType();
            String error = pm.create(viewer, draftName, draftCopy, icon.isAir() ? null : icon);
            if (error != null) {
                fieldError = error;
                viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.5f, 1.0f);
                render();
                return;
            }
            Profile made = pm.find(viewer, draftName);
            profileId = made == null ? null : made.id();
            creating = false;
            stopTyping();
            viewer.sendActionBar(Text.mm("<green>Profil « " + Text.escape(draftName.strip()) + " » créé."));
            viewer.playSound(viewer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.4f, 1.6f);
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

        // Ce que le menu classique avait en plus : carte, profils, ramassage (admins)
        int slot = 0;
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

        // Réglages du menu lui-même
        button(-0.6, -0.55, 1.0, "Taille du menu : " + Math.round(size() * 100) + " %",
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
