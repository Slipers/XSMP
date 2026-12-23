package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.cosmetic.Cosmetics;
import fr.slipers.xsmp.faction.Crew;
import fr.slipers.xsmp.faction.Factions;
import fr.slipers.xsmp.faction.Quest;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * L'onglet Faction (SMP) : à gauche la faction, son niveau et son coffre ; à droite ses quêtes communes de la semaine, ses
 * membres, ce que donnent les niveaux et le classement. Un joueur sans faction a sa propre carte.
 */
final class FactionPage {

    private enum View {
        QUESTS("Quêtes", "i_quete"), MEMBERS("Membres", "i_groupe"), LEVELS("Niveaux", "i_etoile"), TOP("Classement", "i_trophee");

        final String label;
        final String icon;

        View(String label, String icon) {
            this.label = label;
            this.icon = icon;
        }
    }

    private static final double LEFT = -1.27;
    private static final double RIGHT = 0.52;
    private static final double RW = 2.5;
    private static final Color GREEN = Color.fromRGB(0x5dffa0);
    private static final Color LIT = Color.fromRGB(0x18244a);
    private static final Color TRACK = Color.fromRGB(0x22304f);
    private static final Color[] PODIUM = {Color.fromRGB(0xffd35c), Color.fromRGB(0xcfd6e6), Color.fromRGB(0xe0a070)};
    private static final int LEVELS = 5;
    private static final int MEMBERS = 10;

    private final WorldHub hub;
    private final XSMPPlugin plugin;
    private final Player viewer;
    private final Factions factions;
    private View view = View.QUESTS;
    private int levelPage = -1;
    private int memberPage;
    /** L'écran vient de changer : ses éléments arrivent l'un après l'autre. */
    private boolean fresh = true;
    private long seen;
    private int tick;

    FactionPage(WorldHub hub, XSMPPlugin plugin, Player viewer) {
        this.hub = hub;
        this.plugin = plugin;
        this.viewer = viewer;
        this.factions = plugin.factions();
    }

    void view(String name) {
        for (View v : View.values()) {
            if (v.label.equalsIgnoreCase(name)) {
                view = v;
            }
        }
    }

    void draw() {
        Crew c = factions.crew(factions.owner(viewer));
        seen = factions.version();
        card(c);
        for (View v : View.values()) {
            double x = RIGHT + (v.ordinal() - 1.5) * RW / 4;
            boolean on = v == view;
            hub.hot(x, 0.535, RW / 4 - 0.025, 0.11, on ? WorldHub.BTN : WorldHub.DARK, WorldHub.BTN_HOVER, on ? WorldMenu.WHITE : WorldHub.FRAME, null, () -> {
                if (view != v) {
                    view = v;
                    fresh = true;
                    levelPage = -1;
                    hub.sound(Sound.ENTITY_BREEZE_SLIDE, 0.1f, 1.9f);
                }
                hub.pickSound();
                hub.render();
            });
            String label = Holo.tech((on ? "<white>" : "<gray>") + v.label);
            double w = WorldMenu.textWidth(label, 0.21);
            hub.icon(x - w / 2 - 0.03, 0.535, v.icon, on ? Holo.PINK : WorldHub.OFF_TINT, 0.06);
            hub.text(x + 0.03, 0.537, 0.02, label, 0.21);
        }
        switch (view) {
            case QUESTS -> quests(c);
            case MEMBERS -> members(c);
            case LEVELS -> levels(c);
            case TOP -> top(c);
        }
        fresh = false;
    }

    /** Chaque tick : une avancée (la sienne ou celle d'un autre) redessine la page. */
    void animate() {
        if (++tick % 20 == 0 && factions.version() != seen) {
            hub.render();
        }
    }

    private void enter(int first, double x, double y, int i) {
        if (fresh) {
            hub.appear(first, x, y, 0, -0.08, 0.95, i);
        }
    }

    private static Color rgb(String hex) {
        return Color.fromRGB(Integer.parseInt(hex.substring(1), 16));
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static String number(int n) {
        return String.format(Locale.FRANCE, "%,d", n).replace('\u202f', ' ').replace('\u00a0', ' ');
    }

    /** Une jauge : {@code f} de 0 à 1, sur {@code w} unités. */
    private void gauge(double x, double y, double w, double h, double f, Color color) {
        hub.rect(x, y, w, h, 0.012, TRACK);
        double in = w * Math.clamp(f, 0, 1);
        if (in > 0.004) {
            hub.rect(x - w / 2 + in / 2, y, in, h, 0.014, color);
        }
    }

    // ───────────────────────────── La faction ─────────────────────────────

    /** L'emblème : la bannière de la faction, ou la tête du joueur solo. */
    private void emblem(String owner, double x, double y, double size) {
        Faction f = ClaimManager.isPersonal(owner) ? null : plugin.applications().faction(owner);
        if (f != null) {
            hub.item(x, y, 0.03, new ItemStack(f.banner()), size * 1.25);
        } else {
            UUID u = ClaimManager.personalUuid(owner);
            hub.head(x, y, 0.02, u, plugin.claims().playerName(u), size);
        }
    }

    private void card(Crew c) {
        String owner = c.owner();
        boolean solo = ClaimManager.isPersonal(owner);
        ClaimManager claims = plugin.claims();
        String color = factions.color(owner);
        Color tint = rgb(color);
        int level = c.level();
        hub.frame(LEFT, -0.03, 1.0, 1.26, 0.001, WorldHub.PANEL, tint);
        TextDisplay ring = hub.sprite(LEFT, 0.3, 0.012, "anneau", tint, 0.84);
        hub.spin(ring, LEFT, 0.3, "anneau", 0.84, 20, 20);
        emblem(owner, LEFT, 0.31, 0.25);
        double badge = 0.2 / (152 / Holo.DENSITY);
        hub.sprite(LEFT, 0.035, 0.09, "plaque", tint, badge);
        hub.text(LEFT + 0.004, 0.038, 0.1, Holo.title("<white>" + level), level > 9 ? 0.34 : 0.4);

        hub.fitText(LEFT, -0.125, 0.02, Holo.title("<" + color + ">" + Text.escape(claims.ownerName(owner))), 0.46, 0.88);
        boolean max = level >= Crew.MAX_LEVEL;
        gauge(LEFT, -0.225, 0.84, 0.026, max ? 1 : c.into() / (double) Crew.step(level), tint);
        hub.text(LEFT, -0.275, 0.02, Holo.tech(max ? "<gray>Niveau maximum" : "<gray>" + number(c.into()) + " / " + number(Crew.step(level)) + " XP"), 0.15);

        List<UUID> members = claims.members(owner);
        long online = members.stream().filter(u -> Bukkit.getPlayer(u) != null).count();
        int rank = factions.rank(owner);
        int credits = claims.credits(owner) / Math.max(1, claims.chunkCost());
        hub.statRow(LEFT, -0.375, 0.88, "i_groupe", "Membres", solo ? "En solo" : members.size() + (online > 0 ? " (" + online + " en ligne)" : ""));
        hub.statRow(LEFT, -0.482, 0.88, "i_carte", "Territoire", claims.size(owner) + " chunk" + (claims.size(owner) > 1 ? "s" : "") + (credits > 0 ? " +" + credits : ""));
        hub.statRow(LEFT, -0.589, 0.88, "i_trophee", "Classement", rank == 0 ? "-" : "n° " + rank);

        hub.button(LEFT - 0.255, -0.755, 0.49, 0.11, 0.21, "Coffre", "<gray>Le coffre partagé : <white>" + Crew.rows(level) + "</white> rangée" + (Crew.rows(level) > 1 ? "s" : "") + ".\n<gray>Il grandit avec le niveau.", () -> leave(() -> factions.openChest(viewer)));
        hub.button(LEFT + 0.255, -0.755, 0.49, 0.11, 0.21, "Territoire", "<gray>Les chunks, le rituel et les demandes" + (credits > 0 ? "\n<white>" + credits + "</white> <gray>chunk" + (credits > 1 ? "s" : "") + " à prendre" : "") + ".", () -> leave(() -> {
            viewer.performCommand("claim");
            return null;
        }));
    }

    /** Ferme le menu, puis fait ça (une raison s'affiche si ça ne marche pas). */
    private void leave(java.util.function.Supplier<String> then) {
        hub.pickSound();
        plugin.worldMenus().forceClose(viewer);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            String no = viewer.isOnline() ? then.get() : null;
            if (no != null) {
                Text.send(viewer, "<prefix><red>" + no);
            }
        }, 6L);
    }

    // ───────────────────────────── Quêtes ─────────────────────────────

    private static final double CW = 0.815;
    private static final double CH = 0.52;

    private void quests(Crew c) {
        List<Quest> all = factions.quests();
        int done = 0;
        for (int i = 0; i < all.size(); i++) {
            quest(c, all.get(i), i);
            if (c.complete(all.get(i))) {
                done++;
            }
        }
        // Où en est la semaine
        hub.bar(RIGHT, -0.755, RW - 0.025, 0.11, 0.003, "info", WorldHub.PANEL, WorldHub.LINE);
        for (int i = 0; i < all.size(); i++) {
            double x = RIGHT - RW / 2 + 0.1 + i * 0.075;
            hub.sprite(x, -0.755, 0.012, i < done ? "pas_fait" : "pas_apres", i < done ? GREEN : WorldHub.OFF_TINT, 0.72);
        }
        hub.leftText(RIGHT - RW / 2 + 0.6, -0.753, 0.02, Holo.tech(done == all.size() ? "<#5dffa0>Les six sont faites" : "<gray>Les six : <#ffd35c>+" + Factions.ALL_XP + " XP"), 0.18);
        long left = Math.max(0, factions.nextWeek() - System.currentTimeMillis()) / 60_000;
        String when = left >= 1440 ? left / 1440 + " j " + left % 1440 / 60 + " h" : left >= 60 ? left / 60 + " h " + left % 60 + " min" : left + " min";
        hub.icon(RIGHT + RW / 2 - 0.09, -0.755, "i_sablier", WorldHub.OFF_TINT, 0.055);
        hub.rightText(RIGHT + RW / 2 - 0.14, -0.753, 0.02, Holo.tech("<gray>Nouvelles quêtes dans <white>" + when), 0.18);
    }

    private void quest(Crew c, Quest q, int i) {
        double x = RIGHT + (i % 3 - 1) * (CW + 0.027);
        double y = i < 3 ? 0.18 : -0.37;
        boolean done = c.complete(q);
        int target = c.target(q);
        int n = c.done(q);
        String color = q.kind().color;
        Color tint = done ? GREEN : rgb(color);
        int mine = c.part(q, viewer.getUniqueId());
        boolean give = q.kind() == Quest.Kind.LIVRAISON && !done;
        int carried = give ? Math.min(target - n, factions.carried(viewer, q)) : 0;
        String tip = done ? "<#5dffa0>Accomplie</#5dffa0> <gray>· tu en as fait " + number(mine)
                : give && carried > 0 ? "<white>Clique pour donner " + number(carried) + "</white> <gray>· tu en as déjà donné " + number(mine)
                : "<gray>" + q.kind().how + (give ? " <dark_gray>· tu n'en as pas sur toi" : "") + "\n<gray>+" + Factions.QUEST_XP + " XP, et 40 " + Cosmetics.COIN + " à ceux qui ont vraiment aidé";
        int first = hub.drawn();
        hub.hot(x, y, CW, CH, WorldHub.PANEL, give && carried > 0 ? LIT : WorldHub.PANEL, done ? GREEN : give && carried > 0 ? tint : WorldHub.LINE, tip, !give ? null : () -> {
            String no = factions.deliver(viewer, q);
            if (no != null) {
                hub.bar(no);
            }
            hub.render();
        });
        hub.icon(x - CW / 2 + 0.075, y + CH / 2 - 0.075, q.kind().icon, tint, 0.06);
        hub.leftText(x - CW / 2 + 0.125, y + CH / 2 - 0.073, 0.02, Holo.tech("<" + hex(tint) + ">" + q.kind().label), 0.16);
        if (give && carried > 0) {
            // Il a de quoi donner sur lui : la carte devient un bouton
            hub.bar(x + CW / 2 - 0.165, y + CH / 2 - 0.078, 0.25, 0.078, 0.016, "btn", tint, WorldMenu.WHITE);
            hub.text(x + CW / 2 - 0.165, y + CH / 2 - 0.076, 0.024, Holo.tech("<#101a30>Donner " + number(carried)), 0.15);
        } else if (mine > 0 && !done) {
            hub.rightText(x + CW / 2 - 0.055, y + CH / 2 - 0.073, 0.02, Holo.tech("<#7587a8>toi <white>" + number(mine)), 0.14);
        }
        double ix = x - CW / 2 + 0.17;
        double iy = y - 0.005;
        hub.sprite(ix, iy, 0.012, "anneau_fin", tint, 0.5);
        hub.item(ix, iy, 0.03, new ItemStack(q.icon()), 0.135);
        double tx = x - CW / 2 + 0.33;
        hub.leftFit(tx, iy + 0.055, 0.02, Holo.tech("<white>" + q.label()), 0.21, CW - 0.38);
        if (done) {
            hub.icon(tx + 0.03, iy - 0.05, "i_coche", GREEN, 0.06);
            hub.leftText(tx + 0.08, iy - 0.048, 0.02, Holo.tech("<#5dffa0>Accomplie"), 0.19);
        } else {
            String big = Holo.title("<" + color + ">" + number(n));
            hub.leftText(tx, iy - 0.048, 0.02, big, 0.32);
            hub.leftText(tx + WorldMenu.textWidth(big, 0.32) + 0.03, iy - 0.055, 0.02, Holo.tech("<gray>/ " + number(target)), 0.19);
        }
        gauge(x, y - CH / 2 + 0.065, CW - 0.11, 0.024, n / (double) target, tint);
        enter(first, x, y, i);
    }

    // ───────────────────────────── Membres ─────────────────────────────

    private void members(Crew c) {
        List<Quest> quests = factions.quests();
        List<UUID> all = new ArrayList<>(plugin.claims().members(c.owner()));
        all.sort(Comparator.comparingDouble((UUID u) -> -c.share(u, quests)).thenComparing(u -> Bukkit.getPlayer(u) == null).thenComparing(u -> plugin.claims().playerName(u).toLowerCase(Locale.ROOT)));
        hub.frame(RIGHT, -0.105, RW - 0.025, 1.1, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        int pages = Math.max(1, (all.size() + MEMBERS - 1) / MEMBERS);
        memberPage = Math.min(memberPage, pages - 1);
        for (int i = 0; i < MEMBERS && memberPage * MEMBERS + i < all.size(); i++) {
            UUID u = all.get(memberPage * MEMBERS + i);
            Player on = Bukkit.getPlayer(u);
            double x = RIGHT + (i % 2 == 0 ? -0.6 : 0.6);
            double y = 0.33 - i / 2 * 0.195;
            double share = c.share(u, quests);
            String name = plugin.claims().playerName(u);
            int first = hub.drawn();
            hub.bar(x, y, 1.15, 0.165, 0.008, "info", WorldHub.DARK, u.equals(viewer.getUniqueId()) ? Holo.PINK : WorldHub.FRAME);
            hub.head(x - 0.475, y, 0.02, u, name, 0.105);
            hub.leftFit(x - 0.385, y + 0.03, 0.02, (on != null ? "<green>● " : "<dark_gray>● ") + "<white>" + Text.escape(name), 0.22, 0.6);
            gauge(x - 0.105, y - 0.04, 0.56, 0.018, share, share > 0 ? GREEN : TRACK);
            hub.rightText(x + 0.53, y - 0.001, 0.02, Holo.title(share > 0 ? "<#5dffa0>" + Math.max(1, Math.round(share * 100)) + " %" : "<#5a6b8c>0 %"), 0.3);
            enter(first, x, y, i / 2);
        }
        if (pages > 1) {
            pager(-0.755, memberPage, pages, to -> memberPage = to);
        } else {
            hub.text(RIGHT, -0.755, 0.02, Holo.tech("<gray>La part de chacun dans les quêtes de la semaine"), 0.18);
        }
    }

    private void pager(double y, int page, int pages, java.util.function.IntConsumer go) {
        if (page > 0) {
            hub.iconButton(RIGHT - 0.24, y, 0.11, "i_gauche", null, () -> {
                go.accept(page - 1);
                turn();
            });
        }
        hub.text(RIGHT, y, 0.02, Holo.tech("<gray>" + (page + 1) + " / " + pages), 0.2);
        if (page < pages - 1) {
            hub.iconButton(RIGHT + 0.24, y, 0.11, "i_droite", null, () -> {
                go.accept(page + 1);
                turn();
            });
        }
    }

    private void turn() {
        fresh = true;
        hub.pickSound();
        hub.render();
    }

    // ───────────────────────────── Niveaux ─────────────────────────────

    private void levels(Crew c) {
        int level = c.level();
        int pages = (Crew.MAX_LEVEL + LEVELS - 1) / LEVELS;
        if (levelPage < 0) {
            levelPage = (Math.min(Crew.MAX_LEVEL, level + 1) - 1) / LEVELS;
        }
        Color tint = rgb(factions.color(c.owner()));
        double w = (RW - 0.025) / LEVELS;
        // Le fil des niveaux, derrière les cartes
        hub.rect(RIGHT, 0.2, RW - 0.3, 0.008, 0.002, WorldHub.LINE);
        for (int i = 0; i < LEVELS; i++) {
            int l = levelPage * LEVELS + i + 1;
            if (l > Crew.MAX_LEVEL) {
                break;
            }
            double x = RIGHT + (i - (LEVELS - 1) / 2.0) * w;
            double y = -0.105;
            boolean got = l <= level;
            boolean next = l == level + 1;
            Color edge = got ? GREEN : next ? tint : WorldHub.LINE;
            int first = hub.drawn();
            hub.frame(x, y, w - 0.025, 1.1, 0.004, WorldHub.PANEL, edge);
            hub.sprite(x, 0.2, 0.014, "anneau_fin", edge, 0.78);
            hub.text(x + 0.005, 0.205, 0.02, Holo.title((got ? "<white>" : next ? "<" + hex(tint) + ">" : "<#7587a8>") + l), l > 9 ? 0.68 : 0.78);
            double ry = -0.09;
            reward(x, ry, "i_carte", "+1 chunk", got || next);
            if (Crew.rows(l) > Crew.rows(l - 1)) {
                reward(x, ry -= 0.15, "i_coffre", l == 1 ? "Coffre" : "+1 rangée", got || next);
            }
            if (Crew.coins(l) > 0) {
                reward(x, ry -= 0.15, "i_etoile", "+" + Crew.coins(l) + " " + Cosmetics.COIN, got || next);
            }
            if (got) {
                hub.icon(x, -0.57, "i_coche", GREEN, 0.07);
            } else if (next) {
                gauge(x, -0.56, w - 0.13, 0.024, c.into() / (double) Crew.step(level), tint);
                hub.text(x, -0.605, 0.02, Holo.tech("<gray>" + number(c.into()) + " / " + number(Crew.step(level))), 0.14);
            } else {
                hub.icon(x, -0.57, "i_cadenas", WorldHub.OFF_TINT, 0.07);
            }
            enter(first, x, y, i);
        }
        pager(-0.755, levelPage, pages, to -> levelPage = to);
    }

    private void reward(double x, double y, String icon, String label, boolean on) {
        hub.icon(x - 0.155, y, icon, on ? WorldMenu.WHITE : WorldHub.OFF_TINT, 0.065);
        hub.leftFit(x - 0.105, y + 0.002, 0.02, Holo.tech((on ? "<white>" : "<#7587a8>") + label), 0.18, 0.3);
    }

    // ───────────────────────────── Classement ─────────────────────────────

    private void top(Crew c) {
        List<Factions.Row> rows = factions.top();
        hub.frame(RIGHT, -0.105, RW - 0.025, 1.1, 0.001, WorldHub.PANEL, WorldHub.PANEL_EDGE);
        if (rows.isEmpty()) {
            hub.icon(RIGHT, 0.02, "i_trophee", WorldHub.OFF_TINT, 0.26);
            hub.fitText(RIGHT, -0.2, 0.02, Holo.tech("<white>La première quête ouvre le classement"), 0.24, 2.2);
            return;
        }
        for (int i = 0; i < Math.min(7, rows.size()); i++) {
            Factions.Row r = rows.get(i);
            boolean mine = r.owner().equals(c.owner());
            Color tint = i < 3 ? PODIUM[i] : WorldHub.FRAME;
            String color = i < 3 ? "<" + hex(tint) + ">" : "<gray>";
            double y = 0.345 - i * 0.148;
            int first = hub.drawn();
            hub.bar(RIGHT, y, RW - 0.12, 0.13, 0.008, "info", mine ? LIT : WorldHub.DARK, mine ? Holo.PINK : tint);
            hub.text(RIGHT - 1.1, y + 0.002, 0.02, Holo.title(color + (i + 1)), 0.36);
            emblem(r.owner(), RIGHT - 0.94, y, 0.082);
            hub.leftFit(RIGHT - 0.84, y + 0.003, 0.02, Holo.tech("<" + factions.color(r.owner()) + ">" + Text.escape(plugin.claims().ownerName(r.owner()))), 0.24, 0.8);
            hub.text(RIGHT + 0.22, y + 0.003, 0.02, Holo.tech("<gray>" + (ClaimManager.isPersonal(r.owner()) ? "en solo" : r.members() + " membre" + (r.members() > 1 ? "s" : ""))), 0.18);
            hub.text(RIGHT + 0.62, y + 0.003, 0.02, Holo.tech("<gray>" + r.finished() + " quête" + (r.finished() > 1 ? "s" : "")), 0.18);
            hub.rightText(RIGHT + 1.12, y + 0.002, 0.02, Holo.title(color + "Niv. " + r.level()), 0.32);
            enter(first, RIGHT, y, i);
        }
    }
}
