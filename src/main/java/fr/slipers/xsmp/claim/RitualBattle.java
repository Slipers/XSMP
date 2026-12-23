package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Arpenteur;
import fr.slipers.xsmp.boss.Field;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Pillager;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Vindicator;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Les gardiens de l'autel : pendant le rituel, trois vagues de plus en plus dures défendent l'offrande — des morts
 * (zombies, squelettes), puis des gardiens d'acier (armurés, vindicateurs, pillards, un ravageur à 3 défenseurs),
 * puis l'Arpenteur Spectral. Tout se règle sur le nombre de membres du territoire présents.
 */
final class RitualBattle implements Listener {

    enum State { RUNNING, WON, LOST }

    static final int WAVES = 3;
    /** Rayon où les membres du territoire comptent comme défenseurs. */
    static final double ARENA = 32;
    private static final double VIEW = 48;
    private static final double LEASH = 40;
    /** Ticks sans aucun défenseur avant l'échec. */
    static final int ABSENCE = 200;
    /** Durée maximale du combat (10 min). */
    static final int TIMEOUT = 20 * 60 * 10;
    private static final int FIRST_PAUSE = 60;
    private static final int PAUSE = 100;
    /** Vie du boss pour un défenseur (le Warden en a 500), puis + par défenseur en plus. */
    static final double BOSS_HEALTH = 750;
    static final double BOSS_HEALTH_PER_PLAYER = 250;

    private final XSMPPlugin plugin;
    private final NamespacedKey key;
    private Fight fight;

    RitualBattle(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "gardien");
    }

    /** Lance un combat autour de ce point (le sol de l'autel). */
    Fight start(String owner, Location center) {
        if (fight != null) {
            fight.end();
        }
        fight = new Fight(owner, center);
        return fight;
    }

    boolean isGuardian(Entity e) {
        return e != null && e.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** Le vrai auteur d'un coup (le tireur d'une flèche). */
    static Entity source(Entity damager) {
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Entity shooter) {
            return shooter;
        }
        return damager;
    }

    private static boolean vulnerable(Player p) {
        return !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    // ───────────────────────────── Un combat ─────────────────────────────

    final class Fight implements Field {
        private final String owner;
        private final Location center;
        private final Set<UUID> mobs = new LinkedHashSet<>();
        private final Set<UUID> shown = new HashSet<>();
        /** Les défenseurs venus se battre contre l'Arpenteur : son butin est pour eux. */
        private final Set<UUID> brave = new LinkedHashSet<>();
        private final BossBar bar = BossBar.bossBar(Text.mm("<#ffd27f>✦ Les gardiens de l'autel s'éveillent…"), 0f, BossBar.Color.WHITE,
                BossBar.Overlay.NOTCHED_10);
        private int wave;
        private int pause = FIRST_PAUSE;
        private int total;
        private int ticks;
        private int absent;
        private int players = 1;
        private Arpenteur boss;
        private boolean ended;
        private String failure;

        private Fight(String owner, Location center) {
            this.owner = owner;
            this.center = center;
            World w = center.getWorld();
            w.playSound(center, Sound.BLOCK_TRIAL_SPAWNER_OMINOUS_ACTIVATE, 2f, 0.7f);
            w.playSound(center, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.5f, 0.6f);
            title("<#ffd27f>✦ Défendez l'offrande ✦", "<gray>Les gardiens de l'autel s'éveillent", 2500);
            bar();
        }

        @Override
        public Location center() {
            return center.clone();
        }

        @Override
        public double radius() {
            return 22;
        }

        @Override
        public List<Player> fighters() {
            return participants();
        }

        @Override
        public Location spot(double min, double max) {
            return ringPoint(min, max);
        }

        @Override
        public void minions(Location near, int perCall) {
            summonMinions(scaled(4, 2)); // 2 joueurs : 8 serviteurs à mi-vie, 8 au quart
        }

        /** Les défenseurs qui ont affronté l'Arpenteur, encore connectés. */
        List<Player> victors() {
            return brave.stream().map(Bukkit::getPlayer).filter(java.util.Objects::nonNull).toList();
        }

        /** Pourquoi le combat est perdu (null tant qu'il ne l'est pas). */
        String failure() {
            return failure;
        }

        @Override
        public void tag(Entity e) {
            e.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        }

        @Override
        public boolean ally(Entity e) {
            return isGuardian(e);
        }

        /** Les membres du territoire qui défendent l'autel (vivants, à moins de 32 blocs). */
        List<Player> participants() {
            List<Player> list = new ArrayList<>();
            for (Player p : center.getWorld().getPlayers()) {
                if (!p.isDead() && p.getGameMode() != GameMode.SPECTATOR && p.getLocation().distanceSquared(center) <= ARENA * ARENA
                        && plugin.claims().isMember(p.getUniqueId(), owner)) {
                    list.add(p);
                }
            }
            return list;
        }

        /** Tous ceux qui voient le combat (titres, barre). */
        @Override
        public List<Player> viewers() {
            List<Player> list = new ArrayList<>();
            for (Player p : center.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(center) <= VIEW * VIEW) {
                    list.add(p);
                }
            }
            return list;
        }

        State tick() {
            if (ended) {
                return State.LOST;
            }
            ticks++;
            if (ticks > TIMEOUT) {
                failure = "l'autel a attendu trop longtemps (10 min).";
                return State.LOST;
            }
            List<Player> here = participants();
            if (here.isEmpty()) {
                absent++;
                if (absent >= ABSENCE) {
                    failure = "plus aucun membre de " + Text.plain(Text.mm(plugin.claims().ownerTag(owner))) + " ne défendait l'autel.";
                    return State.LOST;
                }
                if (absent % 20 == 1) {
                    warnAbsent();
                }
            } else {
                absent = 0;
            }
            prune();
            if (boss != null) {
                boss.update();
            }
            if (ticks % 5 == 0) {
                bar();
            }
            if (pause > 0) {
                if (--pause == 0) {
                    spawnWave(++wave, here);
                }
                return State.RUNNING;
            }
            if (ticks % 20 == 0) {
                retarget(here);
                leash();
                if (boss != null) {
                    here.forEach(p -> brave.add(p.getUniqueId()));
                }
            }
            boolean cleared = wave < WAVES ? mobs.isEmpty() : boss == null || boss.finished();
            if (!cleared) {
                return State.RUNNING;
            }
            if (boss != null && !boss.killed()) {
                failure = "le gardien a disparu.";
                return State.LOST;
            }
            if (wave >= WAVES) {
                crumble();
                return State.WON;
            }
            pause = PAUSE;
            World w = center.getWorld();
            w.playSound(center, Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 1.2f);
            title("<#7bed9f>✔ Vague " + wave + " repoussée", wave + 1 == WAVES ? "<gray>Quelque chose de bien plus grand approche…"
                    : "<gray>Les gardiens d'acier se rassemblent…", 2500);
            return State.RUNNING;
        }

        private void warnAbsent() {
            int left = Math.max(1, (ABSENCE - absent) / 20 + 1);
            for (UUID u : plugin.claims().members(owner)) {
                Player m = Bukkit.getPlayer(u);
                if (m != null) {
                    m.sendActionBar(Text.mm("<#ff5e5e>⚠ L'autel n'a plus de défenseur : revenez près de lui (" + left + " s) !"));
                }
            }
        }

        private void prune() {
            mobs.removeIf(u -> {
                Entity e = Bukkit.getEntity(u);
                return e == null || !e.isValid() || e.isDead();
            });
        }

        private void retarget(List<Player> here) {
            List<Player> targets = here.stream().filter(RitualBattle::vulnerable).toList();
            if (targets.isEmpty()) {
                return;
            }
            for (UUID u : mobs) {
                if (!(Bukkit.getEntity(u) instanceof Mob m)) {
                    continue;
                }
                if (m.getTarget() instanceof Player t && targets.contains(t)) {
                    continue;
                }
                Player best = null;
                double bd = Double.MAX_VALUE;
                for (Player p : targets) {
                    double d = p.getLocation().distanceSquared(m.getLocation());
                    if (d < bd) {
                        bd = d;
                        best = p;
                    }
                }
                m.setTarget(best);
            }
        }

        private void leash() {
            for (UUID u : mobs) {
                Entity e = Bukkit.getEntity(u);
                if (e != null && (e.getWorld() != center.getWorld() || e.getLocation().distanceSquared(center) > LEASH * LEASH)) {
                    e.teleport(ringPoint(7, 10));
                    e.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, e.getLocation().add(0, 1, 0), 15, 0.3, 0.6, 0.3, 0.02);
                }
            }
        }

        // ───────────── Vagues ─────────────

        private void spawnWave(int n, List<Player> here) {
            players = Math.max(1, Math.min(8, here.size()));
            int p = players;
            World w = center.getWorld();
            switch (n) {
                case 1 -> {
                    // 2 joueurs : 15 zombies + 9 squelettes (taille des vagues 100 %)
                    for (int i = 0; i < scaled(7, 4); i++) {
                        guardian(Zombie.class, ringPoint(7, 12), z -> {
                        });
                    }
                    for (int i = 0; i < scaled(5, 2); i++) {
                        guardian(Skeleton.class, ringPoint(8, 13), s -> hand(s, Material.BOW));
                    }
                    w.playSound(center, Sound.BLOCK_TRIAL_SPAWNER_OMINOUS_ACTIVATE, 2f, 0.9f);
                    title("<#ffd27f>Vague 1 / " + WAVES, "<gray>Les morts gardent l'autel", 2000);
                }
                case 2 -> {
                    // 2 joueurs : 9 zombies armurés, 7 squelettes armurés, 5 vindicateurs, 5 pillards, 1 ravageur
                    for (int i = 0; i < scaled(5, 2); i++) {
                        armoredZombie(ringPoint(7, 12));
                    }
                    for (int i = 0; i < scaled(3, 2); i++) {
                        guardian(Skeleton.class, ringPoint(8, 13), s -> {
                            iron(s, false);
                            hand(s, Material.BOW);
                        });
                    }
                    for (int i = 0; i < scaled(3, 1); i++) {
                        guardian(Vindicator.class, ringPoint(7, 12), v -> {
                            raider(v);
                            hand(v, Material.IRON_AXE);
                        });
                    }
                    for (int i = 0; i < scaled(3, 1); i++) {
                        guardian(Pillager.class, ringPoint(8, 13), pl -> {
                            raider(pl);
                            hand(pl, Material.CROSSBOW);
                        });
                    }
                    int ravagers = p >= 2 ? 1 + (p - 2) / 3 : 0;
                    for (int i = 0; i < ravagers; i++) {
                        guardian(Ravager.class, ringPoint(8, 12), this::raider);
                    }
                    w.playSound(center, Sound.EVENT_RAID_HORN, 3f, 1f);
                    title("<#ff9f43>Vague 2 / " + WAVES, "<gray>Les gardiens d'acier s'éveillent", 2000);
                }
                default -> {
                    Location at = ringPoint(3, 4);
                    boss = new Arpenteur(plugin, this, at, new Arpenteur.Strength(BOSS_HEALTH + BOSS_HEALTH_PER_PLAYER * (p - 1), 1, 1));
                    title("<#7fe9ff>✦ " + Arpenteur.NAME + " ✦", "<gray>Le premier arpenteur réclame son compas", 3000);
                }
            }
            total = Math.max(1, mobs.size());
            retarget(here);
            bar();
        }

        /**
         * Nombre de mobs d'un type : {@code base + perPlayer × joueurs présents}, multiplié par la taille des vagues
         * réglée par les admins (claims.ritual.battle-size, en %). Toujours au moins 1.
         */
        int scaled(int base, int perPlayer) {
            double size = plugin.ritual() == null ? 1.0 : plugin.ritual().battleSize() / 100.0;
            return Math.max(1, (int) Math.round((base + perPlayer * players) * size));
        }

        /** Les serviteurs que le boss appelle à mi-vie et au quart. */
        private void summonMinions(int count) {
            for (int i = 0; i < count; i++) {
                if (i % 2 == 0) {
                    armoredZombie(ringPoint(5, 9));
                } else {
                    guardian(Vindicator.class, ringPoint(5, 9), v -> {
                        raider(v);
                        hand(v, Material.IRON_AXE);
                    });
                }
            }
            retarget(participants());
        }

        private void armoredZombie(Location at) {
            guardian(Zombie.class, at, z -> {
                iron(z, true);
                hand(z, Material.IRON_SWORD);
            });
        }

        @SuppressWarnings("deprecation") // setRemoveWhenFarAway : sinon les gardiens loin des joueurs peuvent disparaître
        private <T extends Mob> void guardian(Class<T> type, Location at, Consumer<T> setup) {
            double mult = 1.2 + 0.1 * (players - 1); // +20 % de vie, +10 % par défenseur en plus
            World w = at.getWorld();
            T mob = w.spawn(at, type, false, m -> {
                tag(m);
                m.setPersistent(false);
                m.setRemoveWhenFarAway(false);
                m.setCanPickupItems(false);
                m.setGlowing(true); // contour visible à travers les murs : on les retrouve facilement
                AttributeInstance hp = m.getAttribute(Attribute.MAX_HEALTH);
                if (hp != null) {
                    hp.setBaseValue(hp.getBaseValue() * mult);
                    m.setHealth(hp.getValue());
                }
                AttributeInstance follow = m.getAttribute(Attribute.FOLLOW_RANGE);
                if (follow != null) {
                    follow.setBaseValue(Math.max(follow.getBaseValue(), 40));
                }
                AttributeInstance reinforcements = m.getAttribute(Attribute.SPAWN_REINFORCEMENTS);
                if (reinforcements != null) {
                    reinforcements.setBaseValue(0);
                }
                setup.accept(m);
            });
            mobs.add(mob.getUniqueId());
            w.spawnParticle(Particle.SOUL_FIRE_FLAME, at.clone().add(0, 0.2, 0), 18, 0.3, 0.1, 0.3, 0.04);
            w.spawnParticle(Particle.SCULK_SOUL, at.clone().add(0, 1, 0), 6, 0.3, 0.6, 0.3, 0.02);
            w.playSound(at, Sound.BLOCK_TRIAL_SPAWNER_SPAWN_MOB, 1f, 0.8f);
        }

        private void raider(Raider r) {
            r.setPatrolLeader(false);
            r.setCanJoinRaid(false);
        }

        private static void hand(Mob m, Material item) {
            EntityEquipment eq = m.getEquipment();
            eq.setItemInMainHand(new ItemStack(item));
        }

        private static void iron(Mob m, boolean full) {
            EntityEquipment eq = m.getEquipment();
            eq.setHelmet(new ItemStack(Material.IRON_HELMET));
            eq.setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
            if (full) {
                eq.setLeggings(new ItemStack(Material.IRON_LEGGINGS));
                eq.setBoots(new ItemStack(Material.IRON_BOOTS));
            }
        }

        /** Un point au sol sur un anneau autour de l'autel (sinon le centre). */
        Location ringPoint(double min, double max) {
            World w = center.getWorld();
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (int tries = 0; tries < 16; tries++) {
                double a = r.nextDouble(Math.PI * 2);
                double d = r.nextDouble(min, max);
                int bx = (int) Math.floor(center.getX() + Math.cos(a) * d);
                int bz = (int) Math.floor(center.getZ() + Math.sin(a) * d);
                for (int by = center.getBlockY() + 5; by >= center.getBlockY() - 6; by--) {
                    Block feet = w.getBlockAt(bx, by, bz);
                    Block below = feet.getRelative(BlockFace.DOWN);
                    if (below.getType().isSolid() && feet.isPassable() && !feet.isLiquid()
                            && feet.getRelative(BlockFace.UP).isPassable() && !feet.getRelative(BlockFace.UP).isLiquid()) {
                        Location l = new Location(w, bx + 0.5, by, bz + 0.5);
                        l.setYaw((float) Math.toDegrees(Math.atan2(-(center.getX() - l.getX()), center.getZ() - l.getZ())));
                        return l;
                    }
                }
            }
            return center.clone().add(r.nextDouble(-2, 2), 0, r.nextDouble(-2, 2));
        }

        // ───────────── Affichage ─────────────

        private void title(String title, String subtitle, long stayMillis) {
            Title t = Title.title(Text.mm(title), Text.mm(subtitle),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(stayMillis), Duration.ofMillis(600)));
            for (Player p : viewers()) {
                p.showTitle(t);
            }
        }

        private void bar() {
            if (pause > 0) {
                float done = 1f - pause / (float) (wave == 0 ? FIRST_PAUSE : PAUSE);
                bar.name(Text.mm(wave == 0 ? "<#ffd27f>✦ Les gardiens de l'autel s'éveillent…"
                        : "<#7bed9f>✔ Vague " + wave + " / " + WAVES + " repoussée <gray>— la suivante approche…"));
                bar.color(BossBar.Color.WHITE);
                bar.progress(clamp(done));
            } else if (wave < WAVES) {
                bar.name(Text.mm((wave == 1 ? "<#ffd27f>" : "<#ff9f43>") + "✦ Gardiens de l'autel <gray>— vague " + wave + " / " + WAVES
                        + " · <white>" + mobs.size() + "</white> restant" + (mobs.size() > 1 ? "s" : "")));
                bar.color(wave == 1 ? BossBar.Color.YELLOW : BossBar.Color.RED);
                bar.progress(clamp(mobs.size() / (float) total));
            } else if (boss != null) {
                bar.name(Text.mm((boss.rage() ? "<#ff5e5e>" : "<#7fe9ff>") + "✦ " + Arpenteur.NAME + " ✦"));
                bar.color(boss.rage() ? BossBar.Color.RED : BossBar.Color.BLUE);
                bar.progress(clamp(boss.progress()));
            }
            Set<UUID> now = new HashSet<>();
            for (Player p : viewers()) {
                now.add(p.getUniqueId());
                if (shown.add(p.getUniqueId())) {
                    BossBars.show(p, bar);
                }
            }
            for (Iterator<UUID> it = shown.iterator(); it.hasNext(); ) {
                UUID u = it.next();
                if (!now.contains(u)) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null) {
                        BossBars.hide(p, bar);
                    }
                    it.remove();
                }
            }
        }

        private static float clamp(float f) {
            return Math.max(0f, Math.min(1f, f));
        }

        // ───────────── Fin ─────────────

        /** Victoire : les serviteurs restants tombent en poussière. */
        private void crumble() {
            for (UUID u : mobs) {
                Entity e = Bukkit.getEntity(u);
                if (e instanceof LivingEntity l && e.isValid()) {
                    l.getWorld().spawnParticle(Particle.SOUL, l.getLocation().add(0, 1, 0), 12, 0.3, 0.6, 0.3, 0.03);
                    l.remove();
                }
            }
            mobs.clear();
        }

        /** Retire tout ce qui reste du combat (victoire, échec, arrêt du serveur). */
        void end() {
            if (ended) {
                return;
            }
            ended = true;
            for (UUID u : mobs) {
                Entity e = Bukkit.getEntity(u);
                if (e != null && e.isValid()) {
                    e.getWorld().spawnParticle(Particle.SMOKE, e.getLocation().add(0, 1, 0), 10, 0.3, 0.6, 0.3, 0.02);
                    e.remove();
                }
            }
            mobs.clear();
            if (boss != null) {
                boss.remove();
            }
            for (UUID u : shown) {
                Player p = Bukkit.getPlayer(u);
                if (p != null) {
                    BossBars.hide(p, bar);
                }
            }
            shown.clear();
            if (fight == this) {
                fight = null;
            }
        }
    }

    // ───────────────────────────── Événements ─────────────────────────────

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        if (!isGuardian(event.getEntity())) {
            return;
        }
        event.getDrops().clear();
        if (fight != null && fight.boss != null && fight.boss.is(event.getEntity())) {
            event.setDroppedExp(150);
        }
    }

    /** Les gardiens ne chassent que les joueurs. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (isGuardian(event.getEntity()) && event.getTarget() != null && !(event.getTarget() instanceof Player)) {
            event.setCancelled(true);
        }
    }

    /** Pas de brûlure au soleil. */
    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) {
        if (event.getClass() == EntityCombustEvent.class && isGuardian(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** Pas de tirs entre gardiens. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFriendlyFire(EntityDamageByEntityEvent event) {
        if (isGuardian(event.getEntity()) && isGuardian(source(event.getDamager()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent event) {
        if (isGuardian(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeash(PlayerLeashEntityEvent event) {
        if (isGuardian(event.getEntity())) {
            event.setCancelled(true);
        }
    }
}
