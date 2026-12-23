package fr.slipers.xsmp.minigame;

import fr.slipers.xsmp.duel.BotLevel;
import fr.slipers.xsmp.gui.Holo;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Parkour et course en élytres : des points de passage ou des anneaux à franchir dans l'ordre, au plus vite. À
 * l'entraînement, un fantôme court à côté ; à plusieurs, tout le monde part ensemble.
 */
final class RaceMatch extends MiniMatch {

    /** Après le premier arrivé, les autres ont encore ce temps (ticks), et la course ne dure jamais plus que ça. */
    private static final int CHASE = 45 * 20;
    private static final int LIMIT = 10 * 60 * 20;
    private static final int LIMIT_TRAINING = 20 * 60 * 20;
    /** Tolérance autour d'un anneau, et vitesse en repartant du dernier. */
    private static final double SLACK = 1.3;
    private static final int ROCKETS = 3;
    private static final int BACK = 3;
    private static final int AGAIN = 5;

    private final boolean fly;
    private int deadline;
    private ItemStack rocket;

    RaceMatch(MiniGames games, int id, Party party, Stage stage, Ground ground) {
        super(games, id, party, stage, ground);
        this.fly = stage.game == Game.ELYTRA;
        this.deadline = party.training ? LIMIT_TRAINING : LIMIT;
    }

    private int count() {
        return fly ? ground.plan.rings.size() : ground.plan.points.size();
    }

    /** Points de passage à franchir (le départ du parkour n'en est pas un). */
    private int goals() {
        return fly ? count() : count() - 1;
    }

    private int passed(Seat s) {
        return fly ? s.next : s.next - 1;
    }

    @Override
    void build() {
        if (!party.training || party.rival == null) {
            return;
        }
        Seat s = seats.getFirst();
        Player p = player(s);
        if (p == null) {
            return;
        }
        Trace t;
        String name;
        ResolvableProfile look;
        BotLevel l = party.rival.level();
        if (l != null) {
            t = games.scores().levels(stage)[l.ordinal()];
            name = "<" + l.color + ">Fantôme " + l.label.toLowerCase(java.util.Locale.ROOT);
            look = l.profile();
        } else {
            t = games.scores().ghost(party.rival.ghost(), stage);
            boolean mine = party.rival.ghost().equals(p.getUniqueId());
            name = "<#c9a7ff>" + (mine ? "Ton record" : "Record de " + Text.escape(party.rival.name()));
            look = mine ? ResolvableProfile.resolvableProfile(p.getPlayerProfile()) : ResolvableProfile.resolvableProfile().uuid(party.rival.ghost()).name(party.rival.name()).build();
        }
        if (t != null) {
            s.ghost = new Ghost(plugin, p, ground, t, name, look);
            s.splits = splits(t);
            ghostTime = t.time;
        }
    }

    /** À quel tick cette course a franchi chaque point de passage (0 : jamais). */
    private int[] splits(Trace t) {
        int[] all = new int[count()];
        int next = fly ? 0 : 1;
        Plan.Spot old = t.at(0);
        for (int k = 1; k <= t.time && next < all.length; k++) {
            Plan.Spot s = t.at(k);
            if (fly ? crossed(ground.plan.rings.get(next), vec(old), vec(s), 6) == 1 : reached(ground.plan.points.get(next), s.x(), s.y(), s.z())) {
                all[next++] = k;
            }
            old = s;
        }
        return all;
    }

    private static Vector vec(Plan.Spot s) {
        return new Vector(s.x(), s.y(), s.z());
    }

    // ───────────────────────────── Départ ─────────────────────────────

    @Override
    Plan.Spot spot(Seat s) {
        return ground.plan.starts.get(seats.indexOf(s) % ground.plan.starts.size());
    }

    @Override
    void seated(Seat s) {
        Player p = player(s);
        if (p == null) {
            return;
        }
        games.ready(p);
        freeze(p, true);
        s.alive = true;
        s.next = fly ? 0 : 1;
        s.done = -1;
        s.step = 0;
        s.stuck = 0;
        s.prev = null;
        s.rec = new Trace.Recorder();
        p.teleport(at(spot(s)));
        plugin.ranks().collisions(p, false);
        items(p);
        if (s.bar == null) {
            s.bar = BossBar.bossBar(Component.empty(), 0, fly ? BossBar.Color.YELLOW : BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        }
        show(s, s.bar);
        if (fly) {
            ground.gates(p, 0);
        }
        if (s.ghost != null) {
            s.ghost.tick(0);
        }
    }

    private void items(Player p) {
        var inv = p.getInventory();
        inv.clear();
        if (fly) {
            ItemStack wings = new ItemStack(Material.ELYTRA);
            wings.editMeta(m -> m.setUnbreakable(true));
            inv.setChestplate(wings);
            ItemStack r = rocket().clone();
            r.setAmount(ROCKETS);
            inv.setItem(0, r);
        }
        inv.setItem(BACK, named(Material.RECOVERY_COMPASS, "<#6fd3ff>" + (fly ? "Dernier anneau" : "Dernier point")));
        if (party.training) {
            inv.setItem(AGAIN, named(Material.CLOCK, "<#ffd166>Recommencer"));
        }
        inv.setHeldItemSlot(0);
        games.quitItem(p);
    }

    private static ItemStack named(Material m, String mm) {
        ItemStack it = new ItemStack(m);
        it.editMeta(x -> x.displayName(Text.mm("<!italic>" + mm)));
        return it;
    }

    private ItemStack rocket() {
        if (rocket == null) {
            rocket = new ItemStack(Material.FIREWORK_ROCKET);
            rocket.editMeta(FireworkMeta.class, m -> {
                m.setPower(1);
                m.displayName(Text.mm("<!italic><#ffb35c>Fusée"));
            });
        }
        return rocket;
    }

    @Override
    String subtitle() {
        return fly ? "<gray>Traverse les anneaux dans l'ordre" : "<gray>" + goals() + " points de passage";
    }

    @Override
    void go() {
        for (Seat s : seats) {
            Player p = player(s);
            if (p != null) {
                s.prev = null;
                if (fly) {
                    launch(s, p, p.getLocation().getDirection());
                }
            }
        }
    }

    /** Lance ce joueur en vol dans cette direction. */
    private void launch(Seat s, Player p, Vector dir) {
        Vector d = dir.clone().setY(0);
        d = d.lengthSquared() < 1e-4 ? new Vector(1, 0, 0) : d.normalize();
        p.setVelocity(d.multiply(0.9).setY(0.62));
        s.backAt = clock;
    }

    // ───────────────────────────── Course ─────────────────────────────

    @Override
    void play() {
        for (Seat s : seats) {
            if (s.ghost != null) {
                s.ghost.tick(clock);
            }
            Player p = player(s);
            if (p == null || s.done >= 0 || s.gone || p.getWorld() != ground.world) {
                continue;
            }
            Location l = p.getLocation();
            double x = l.getX() - ground.ox;
            double y = l.getY();
            double z = l.getZ() - ground.oz;
            if (clock % Trace.EVERY == 1) {
                s.rec.add(x, y, z, l.getYaw(), l.getPitch());
            }
            if (fly) {
                fly(s, p, new Vector(x, y, z));
            } else {
                run(s, p, x, y, z);
            }
        }
        if (clock >= deadline || seats.stream().allMatch(s -> s.gone || s.done >= 0)) {
            finish();
        } else if (deadline - clock <= 10 * 20 && (deadline - clock) % 20 == 0 && !party.training) {
            for (Seat s : seats) {
                Player p = player(s);
                if (p != null) {
                    if (s.done < 0) {
                        title(p, " ", "<#ff6b81>" + (deadline - clock) / 20, 0, 900, 100);
                    }
                    p.playSound(p, Sound.BLOCK_NOTE_BLOCK_HAT, 0.6f, 1.2f);
                }
            }
        }
    }

    private static boolean reached(Plan.Point q, double x, double y, double z) {
        return Math.hypot(x - q.x(), z - q.z()) <= q.r() && Math.abs(y - q.y()) < 2.5;
    }

    private void run(Seat s, Player p, double x, double y, double z) {
        Plan plan = ground.plan;
        if (reached(plan.points.get(s.next), x, y, z)) {
            pass(s, p);
            return;
        }
        // Où il en est, d'appui en appui
        for (int i = Math.max(0, s.step - 1); i < Math.min(plan.steps.size(), s.step + 8); i++) {
            Plan.Step t = plan.steps.get(i);
            if (i > s.step && Math.hypot(x - t.x(), z - t.z()) < 1.7 && Math.abs(y - t.y()) < 1.3) {
                s.step = i;
            }
        }
        if (y < plan.points.get(s.next - 1).low()) {
            back(s, p);
        } else if (clock % 6 == 0) {
            // Le prochain point brille pour lui
            Plan.Point q = plan.points.get(s.next);
            if (Math.hypot(x - q.x(), z - q.z()) < 60) {
                double a = clock * 0.12;
                Particle.DustOptions dust = new Particle.DustOptions(Ground.rgb(stage.color), 1.4f);
                for (int i = 0; i < 6; i++) {
                    double b = a + i * Math.PI / 3;
                    p.spawnParticle(Particle.DUST, ground.ox + q.x() + Math.cos(b) * q.r() * 0.7, q.y() + 0.25 + (i % 2) * 0.5, ground.oz + q.z() + Math.sin(b) * q.r() * 0.7, 1, 0, 0, 0, 0, dust);
                }
            }
        }
    }

    /** 1 : traversé, −1 : passé à côté, 0 : pas encore là. */
    private static int crossed(Plan.Ring r, Vector from, Vector to, double slack) {
        double a = (from.getX() - r.x()) * r.dx() + (from.getY() - r.y()) * r.dy() + (from.getZ() - r.z()) * r.dz();
        double b = (to.getX() - r.x()) * r.dx() + (to.getY() - r.y()) * r.dy() + (to.getZ() - r.z()) * r.dz();
        if (a > 0 || b <= 0) {
            return 0;
        }
        double t = b - a < 1e-6 ? 1 : -a / (b - a);
        double x = from.getX() + (to.getX() - from.getX()) * t - r.x();
        double y = from.getY() + (to.getY() - from.getY()) * t - r.y();
        double z = from.getZ() + (to.getZ() - from.getZ()) * t - r.z();
        return Math.sqrt(x * x + y * y + z * z) <= r.r() + slack ? 1 : -1;
    }

    private void fly(Seat s, Player p, Vector at) {
        Vector now = at.clone().add(new Vector(0, 0.3, 0));
        Vector old = s.prev;
        s.prev = now;
        int since = clock - s.backAt;
        if (since < 14) {
            // Il vient d'être lancé : les ailes s'ouvrent dès qu'il est en l'air
            if (since >= 3 && !p.isGliding() && !p.isOnGround()) {
                p.setGliding(true);
                p.fireworkBoost(rocket());
            }
            return;
        }
        if (old != null && old.distanceSquared(now) < 100) {
            int c = crossed(ground.plan.rings.get(s.next), old, now, SLACK);
            if (c == 1) {
                pass(s, p);
                return;
            }
            if (c == -1) {
                p.sendActionBar(Text.mm(Holo.tech("<#ff6b81>Anneau manqué")));
                back(s, p);
                return;
            }
        }
        s.stuck = p.isGliding() && old != null && old.distanceSquared(now) > 0.01 ? 0 : s.stuck + 1;
        if (at.getY() < ground.plan.low || p.isInWater() || p.isOnGround() && s.stuck > 1 || s.stuck > 25) {
            back(s, p);
        } else if (!p.isGliding() && !p.isOnGround()) {
            p.setGliding(true);
        }
    }

    /** Un point de passage ou un anneau de plus. */
    private void pass(Seat s, Player p) {
        int i = s.next++;
        String gap = "";
        if (s.splits != null && s.splits[i] > 0) {
            int d = clock - s.splits[i];
            gap = " <dark_gray>·</dark_gray> " + (d <= 0 ? "<#8dffb0>" : "<#ff8a96>") + Trace.gap(d);
        }
        if (s.next >= count()) {
            arrived(s, p);
            return;
        }
        p.sendActionBar(Text.mm(Holo.tech("<white>" + passed(s) + "<gray>/" + goals() + " <dark_gray>·</dark_gray> <white>" + Trace.clock(clock) + gap)));
        if (fly) {
            p.fireworkBoost(rocket());
            ground.gates(p, s.next);
            p.playSound(p, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 0.9f + 0.6f * s.next / count());
            p.playSound(p, Sound.ENTITY_BREEZE_WIND_BURST, 0.35f, 1.7f);
        } else {
            Plan.Point q = ground.plan.points.get(i);
            Location at = new Location(ground.world, ground.ox + q.x(), q.y() + 0.6, ground.oz + q.z());
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.9f, 1.2f);
            p.playSound(p, Sound.ENTITY_PLAYER_LEVELUP, 0.4f, 1.6f);
            p.spawnParticle(Particle.FIREWORK, at, 22, 0.9, 0.3, 0.9, 0.06);
        }
    }

    /** Tombé, ou anneau manqué : on repart du dernier point franchi. */
    private void back(Seat s, Player p) {
        if (state != State.PLAYING || s.done >= 0 || clock < 5) {
            return;
        }
        s.stuck = 0;
        s.prev = null;
        if (!fly) {
            Plan.Point q = ground.plan.points.get(s.next - 1);
            Plan.Spot spot = s.next == 1 ? spot(s) : new Plan.Spot(q.x(), q.y(), q.z(), q.yaw(), 4);
            p.setFallDistance(0);
            p.setVelocity(new Vector());
            p.teleport(at(spot));
            for (int i = 0; i < ground.plan.steps.size(); i++) {
                Plan.Step t = ground.plan.steps.get(i);
                if (Math.hypot(t.x() - q.x(), t.z() - q.z()) < 0.1 && Math.abs(t.y() - q.y()) < 0.1) {
                    s.step = i;
                }
            }
            p.playSound(p, Sound.ENTITY_ENDERMAN_TELEPORT, 0.4f, 1.5f);
            return;
        }
        if (s.next == 0) {
            Location at = at(spot(s));
            p.setGliding(false);
            p.teleport(at);
            launch(s, p, at.getDirection());
            return;
        }
        Plan.Ring r = ground.plan.rings.get(s.next - 1);
        Plan.Ring to = ground.plan.rings.get(s.next);
        Vector dir = new Vector(to.x() - r.x(), to.y() - r.y(), to.z() - r.z()).normalize();
        Location at = new Location(ground.world, ground.ox + r.x(), r.y(), ground.oz + r.z());
        at.setDirection(dir);
        p.teleport(at);
        p.setGliding(true);
        p.setVelocity(dir.multiply(1.1));
        p.fireworkBoost(rocket());
        s.backAt = clock - 10; // le prochain anneau compte presque tout de suite
        p.playSound(p, Sound.ENTITY_ENDERMAN_TELEPORT, 0.4f, 1.5f);
    }

    @Override
    void use(Seat s, Player p, int slot) {
        if (slot == BACK) {
            back(s, p);
        } else if (slot == AGAIN && party.training && (state == State.PLAYING || state == State.COUNTDOWN && countdown < 2)) {
            restart(s);
        }
    }

    private void restart(Seat s) {
        deadline = LIMIT_TRAINING;
        seated(s);
        start(3);
    }

    // ───────────────────────────── Arrivée ─────────────────────────────

    private int arrivedCount() {
        return (int) seats.stream().filter(s -> s.done >= 0).count();
    }

    private void arrived(Seat s, Player p) {
        s.done = clock;
        Location l = p.getLocation();
        s.rec.add(l.getX() - ground.ox, l.getY(), l.getZ() - ground.oz, l.getYaw(), l.getPitch());
        int place = arrivedCount();
        Scores sc = games.scores();
        int before = sc.best(s.id, stage);
        Scores.Best server = sc.record(stage);
        boolean best = sc.offer(s.id, s.name, stage, s.done, s.rec.done(s.done));
        boolean first = best && (server == null || s.done < server.ticks());
        s.before = before;
        s.best = best;
        s.server = first;
        Medal m = sc.medal(stage, s.done);
        String small = first ? "<#ffd166>Record du serveur !" : best && before > 0 ? "<#8dffb0>Ton record ! <gray>" + Trace.gap(s.done - before) : m != null ? "<gray>Médaille " + m.colored() : party.training ? "<gray>Record : " + Trace.clock(before) : "<gray>" + place + (place == 1 ? "er" : "e") + " arrivé";
        title(p, "<" + stage.game.color + ">" + Trace.clock(s.done), small, 50, 3200, 400);
        p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, best ? 1.1f : 1.4f);
        p.spawnParticle(Particle.FIREWORK, l.clone().add(0, 1.5, 0), 60, 1.2, 1, 1.2, 0.12);
        if (fly) {
            ground.gates(p, -1);
        }
        if (!party.training) {
            chat("<dark_gray>▸</dark_gray> " + s.colored() + " <gray>arrive en <white>" + Trace.clock(s.done));
            if (place == 1) {
                deadline = Math.min(deadline, clock + CHASE);
                for (Seat o : seats) {
                    Player q = player(o);
                    if (q != null && o != s && o.done < 0) {
                        q.sendActionBar(Text.mm(Holo.tech("<#ffd166>Plus que " + CHASE / 20 + " s pour arriver")));
                    }
                }
            }
        }
        if (seats.stream().anyMatch(o -> o != s && !o.gone && o.done < 0)) {
            watch(p, null);
        } else if (fly) {
            p.setGliding(false);
            p.setGameMode(GameMode.SPECTATOR);
        }
    }

    /** Qui est devant : les arrivés au temps, puis les autres à la distance. */
    private final Comparator<Seat> order = Comparator.comparing((Seat s) -> s.gone).thenComparing(s -> s.done < 0 ? Integer.MAX_VALUE : s.done).thenComparing(s -> -progress(s));

    /** Part du parcours déjà faite, de 0 à 1. */
    double progress(Seat s) {
        if (s.done >= 0) {
            return 1;
        }
        if (!fly) {
            return s.step / (double) Math.max(1, ground.plan.steps.size() - 1);
        }
        double part = 0;
        if (s.prev != null && s.next < count()) {
            Plan.Ring to = ground.plan.rings.get(s.next);
            Plan.Spot from = s.next == 0 ? ground.plan.starts.getFirst() : null;
            Plan.Ring r = s.next == 0 ? null : ground.plan.rings.get(s.next - 1);
            double all = r == null ? Math.hypot(to.x() - from.x(), to.z() - from.z()) : Math.hypot(to.x() - r.x(), to.z() - r.z());
            part = Math.max(0, Math.min(0.99, 1 - Math.hypot(to.x() - s.prev.getX(), to.z() - s.prev.getZ()) / Math.max(1, all)));
        }
        return Math.min(0.999, (s.next + part) / count());
    }

    private void rank() {
        List<Seat> all = new ArrayList<>(seats);
        all.sort(order);
        for (int i = 0; i < all.size(); i++) {
            all.get(i).place = i + 1;
        }
    }

    private void finish() {
        rank();
        for (Seat s : seats) {
            Player p = player(s);
            if (p != null && !party.training) {
                boolean won = s.place == 1 && s.done >= 0;
                title(p, won ? "<#8dffb0>Victoire !" : "<white>" + s.place + "e sur " + seats.size(), s.done >= 0 ? "<gray>" + Trace.clock(s.done) : "<gray>Pas arrivé à temps", 80, 3200, 400);
            }
            if (p != null && s.done < 0) {
                watch(p, null);
            }
        }
        end();
    }

    @Override
    void after() {
        for (Seat s : seats) {
            if (s.ghost != null) {
                s.ghost.tick(clock + age);
            }
        }
    }

    @Override
    void bars() {
        if (state == State.LOADING) {
            return;
        }
        List<Seat> all = null;
        for (Seat s : seats) {
            if (s.bar == null || s.gone) {
                continue;
            }
            StringBuilder b = new StringBuilder("<" + stage.color + ">" + stage.label);
            if (!party.training && state == State.PLAYING) {
                if (all == null) {
                    all = new ArrayList<>(seats);
                    all.sort(order);
                }
                int place = all.indexOf(s) + 1;
                b.append(" <dark_gray>·</dark_gray> <white>").append(place).append(place == 1 ? "er" : "e").append("<gray>/").append(seats.size());
            }
            b.append(" <dark_gray>·</dark_gray> <white>").append(Trace.clock(s.done >= 0 ? s.done : state == State.PLAYING ? clock : 0));
            b.append(" <dark_gray>·</dark_gray> <gray>").append(fly ? "Anneau" : "Point").append(" <white>").append(Math.max(0, passed(s))).append("</white>/").append(goals());
            s.bar.name(Text.mm(Holo.tech(b.toString())));
            s.bar.progress((float) Math.max(0, Math.min(1, progress(s))));
        }
    }

    @Override
    void left(Seat s) {
        tidy(s);
        Player p = org.bukkit.Bukkit.getPlayer(s.id);
        if (p != null) {
            if (fly) {
                ground.gates(p, -1);
            }
            plugin.ranks().collisions(p, true);
        }
        if (!inside() || state == State.OVER) {
            return;
        }
        if (humans() == 0) {
            games.abort(this);
        } else if (!party.training && humans() < 2 && arrivedCount() == 0) {
            seats.stream().filter(o -> !o.gone).forEach(o -> chat("<prefix><gray>Tu es seul en course : tu peux finir pour le temps, ou quitter."));
        }
    }

    private void tidy(Seat s) {
        if (s.ghost != null) {
            s.ghost.remove();
            s.ghost = null;
        }
        if (s.bar != null) {
            BossBars.hideEverywhere(s.bar);
        }
    }

    @Override
    Outcome outcome(Seat me, int coins, String origin) {
        List<Seat> all = new ArrayList<>(seats);
        all.sort(Comparator.comparingInt(s -> s.place));
        List<Outcome.Row> rows = new ArrayList<>();
        for (Seat s : all) {
            rows.add(new Outcome.Row(s.id, s.name, s.color, false, s.done >= 0 ? Trace.clock(s.done) : (int) (progress(s) * 100) + " %", s.place));
        }
        int place = me.place;
        int rival = 0;
        if (party.training && party.rival != null) {
            BotLevel l = party.rival.level();
            rival = ghostTime;
            boolean won = me.done >= 0 && (rival == 0 || me.done <= rival);
            place = won ? 1 : 2;
            if (rival > 0) {
                String who = l != null ? "Fantôme " + l.label.toLowerCase(java.util.Locale.ROOT) : party.rival.ghost().equals(me.id) ? "Ton record" : party.rival.name();
                Outcome.Row g = new Outcome.Row(l != null ? null : party.rival.ghost(), who, l != null ? l.color : "#c9a7ff", true, Trace.clock(rival), won ? 2 : 1);
                rows = won ? List.of(rows.getFirst(), g) : List.of(g, new Outcome.Row(me.id, me.name, me.color, false, rows.getFirst().score(), 2));
            }
        }
        Outcome.Race race = new Outcome.Race(Math.max(0, me.done), me.before, me.best, me.server, games.scores().medal(stage, me.done), rival);
        return new Outcome(stage.game, stage, party.training, party.rival, 1, rows, place, race, coins, origin, System.currentTimeMillis());
    }

    /** Durée de la course du fantôme (record), gardée pour le résultat. */
    private int ghostTime;

    @Override
    void clear() {
        for (Seat s : seats) {
            Player p = player(s);
            if (p != null) {
                if (fly) {
                    ground.gates(p, -1);
                }
                plugin.ranks().collisions(p, true);
            }
            tidy(s);
        }
    }
}
