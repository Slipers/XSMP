package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.discord.DiscordEvent;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.MonthDay;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Thème de Noël (du 1er décembre au 6 janvier par défaut) : préfixe et nom du serveur aux couleurs de Noël, MOTD et
 * tab list avec compte à rebours, flocons de neige, petit cadeau chaque jour, vœux le 25 décembre et feu d'artifice
 * au Nouvel An. Rien qui change l'équilibre du jeu.
 */
public final class Christmas implements Listener {

    private static final String FILE = "noel.yml";
    /** Mélodie de « Vive le vent » : {tick, hauteur} sur des cloches de note block. */
    private static final float E = 0.891f, G = 1.059f, C = 0.707f, D = 0.794f;
    private static final float[][] JINGLE = {{0, E}, {4, E}, {8, E}, {16, E}, {20, E}, {24, E}, {32, E}, {36, G}, {40, C}, {44, D}, {48, E}};
    private static final Material[] DISCS = {Material.MUSIC_DISC_CAT, Material.MUSIC_DISC_BLOCKS, Material.MUSIC_DISC_CHIRP,
            Material.MUSIC_DISC_MALL, Material.MUSIC_DISC_MELLOHI, Material.MUSIC_DISC_STAL, Material.MUSIC_DISC_STRAD};

    /** Un objet possible dans le cadeau du jour : nom au singulier / pluriel, quantité min et max. */
    record Gift(Material material, String one, String many, int min, int max) {
    }

    static final List<Gift> GIFTS = List.of(
            new Gift(Material.COOKIE, "biscuit", "biscuits", 6, 12),
            new Gift(Material.PUMPKIN_PIE, "tarte à la citrouille", "tartes à la citrouille", 2, 4),
            new Gift(Material.CAKE, "gâteau", "gâteaux", 1, 1),
            new Gift(Material.FIREWORK_ROCKET, "fusée", "fusées", 3, 6),
            new Gift(Material.RED_CANDLE, "bougie rouge", "bougies rouges", 2, 4),
            new Gift(Material.GREEN_CANDLE, "bougie verte", "bougies vertes", 2, 4),
            new Gift(Material.SNOWBALL, "boule de neige", "boules de neige", 8, 16),
            new Gift(Material.GOLDEN_CARROT, "carotte dorée", "carottes dorées", 2, 4),
            new Gift(Material.SWEET_BERRIES, "baie sucrée", "baies sucrées", 6, 12),
            new Gift(Material.SPRUCE_SAPLING, "pousse de sapin", "pousses de sapin", 2, 4),
            new Gift(Material.LANTERN, "lanterne", "lanternes", 2, 3),
            new Gift(Material.HONEY_BOTTLE, "fiole de miel", "fioles de miel", 1, 2));

    private final XSMPPlugin plugin;
    private final NamespacedKey fireworkKey;
    private final Random random = new Random();
    private YamlConfiguration data = new YamlConfiguration();
    private BukkitTask task;
    private boolean themed;
    private long ticks;
    private LocalDate lastDay;
    private int lastCountdown = -1;

    public Christmas(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.fireworkKey = new NamespacedKey(plugin, "noel-firework");
    }

    // ───────────────────────── Réglages ─────────────────────────

    public boolean enabled() {
        return plugin.getConfig().getBoolean("christmas.enabled", true);
    }

    private boolean option(String key) {
        return plugin.getConfig().getBoolean("christmas." + key, true);
    }

    public MonthDay from() {
        return monthDay(plugin.getConfig().getString("christmas.from", "12-01"), MonthDay.of(12, 1));
    }

    public MonthDay until() {
        return monthDay(plugin.getConfig().getString("christmas.until", "01-06"), MonthDay.of(1, 6));
    }

    private static MonthDay monthDay(String s, MonthDay def) {
        try {
            return MonthDay.parse("--" + s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** Le thème est-il en place aujourd'hui ? */
    public boolean active() {
        return enabled() && inSeason(today(), from(), until());
    }

    /** Période qui peut passer d'une année à l'autre (du 1er décembre au 6 janvier inclus). */
    public static boolean inSeason(LocalDate d, MonthDay from, MonthDay until) {
        MonthDay md = MonthDay.from(d);
        if (!from.isAfter(until)) {
            return !md.isBefore(from) && !md.isAfter(until);
        }
        return !md.isBefore(from) || !md.isAfter(until);
    }

    private ZonedDateTime now() {
        return plugin.access().now();
    }

    private LocalDate today() {
        return now().toLocalDate();
    }

    /** Clé du message de Noël s'il existe et que le thème est en place (« motd-open » → « motd-open-noel »). */
    public String key(String base) {
        return active() && plugin.getConfig().isString("messages." + base + "-noel") ? base + "-noel" : base;
    }

    /** Ligne du compte à rebours (MiniMessage) : Noël dans 7 jours, Joyeux Noël, Nouvel An, Bonne année... */
    public static String countdown(LocalDate d) {
        int day = d.getDayOfMonth();
        if (d.getMonthValue() == 12) {
            if (day < 24) {
                int left = 25 - day;
                return "<white>❄ Noël dans <red>" + left + " jour" + (left > 1 ? "s" : "") + "</red> ❄";
            }
            if (day == 24) {
                return "<gold>★ C'est le réveillon de Noël ce soir ! ★";
            }
            if (day == 25) {
                return "<red>★ <white>Joyeux Noël</white> ! ★";
            }
            if (day < 31) {
                int left = 32 - day;
                return "<aqua>✦ Nouvel An dans <white>" + left + " jours</white> ✦";
            }
            return "<gold>✦ Réveillon du Nouvel An ce soir ! ✦";
        }
        return "<gold>✦ <white>Bonne année " + d.getYear() + "</white> ! ✦";
    }

    public String countdown() {
        return countdown(today());
    }

    // ───────────────────────── Cycle de vie ─────────────────────────

    public void start() {
        load();
        lastDay = today();
        applyTheme();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 10L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        save();
        Text.theme(null, null);
    }

    /** Après /xsmp reload ou un changement de réglage : remet (ou retire) le préfixe et le nom de Noël. */
    public void applyTheme() {
        themed = active();
        if (themed) {
            Text.theme(plugin.getConfig().getString("christmas.prefix"), plugin.getConfig().getString("christmas.server-name"));
        } else {
            Text.theme(null, null);
        }
        if (plugin.serverIcon() != null) {
            plugin.serverIcon().load();
        }
    }

    private void tick() {
        ticks++;
        if (active() != themed) {
            applyTheme();
        }
        if (!active()) {
            return;
        }
        ZonedDateTime now = now();
        if (option("snow") && ticks % 2 == 0) {
            snow();
        }
        LocalDate today = now.toLocalDate();
        if (!today.equals(lastDay)) {
            lastDay = today;
            if (option("gifts")) {
                for (Player p : Text.audience()) {
                    giveDaily(p);
                }
            }
        }
        if (today.getMonthValue() == 12 && today.getDayOfMonth() == 25) {
            christmasDay(now);
        }
        if (option("new-year")) {
            newYear(now);
        }
    }

    // ───────────────────────── Neige ─────────────────────────

    /** Quelques flocons autour de chaque joueur dehors, dans le monde normal (visibles par lui seul). */
    private void snow() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            World w = p.getWorld();
            if (w.getEnvironment() != World.Environment.NORMAL || !plugin.settings().get(p, PlayerSettings.Setting.SNOW)) {
                continue;
            }
            Location loc = p.getLocation();
            if (w.getHighestBlockYAt(loc) > loc.getBlockY() + 1) {
                continue; // sous un toit ou sous terre
            }
            p.spawnParticle(Particle.SNOWFLAKE, loc.clone().add(0, 5, 0), 14, 7, 2.5, 7, 0.01);
        }
    }

    // ───────────────────────── Cadeau du jour ─────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> greet(id), 100L);
    }

    /** Son cadeau du jour ; s'il est déjà parti dans un donjon, il l'aura en rentrant. */
    private void greet(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p == null || !active() || !option("gifts") || Text.isolated(p)) {
            return;
        }
        if (plugin.dungeons() != null && plugin.dungeons().busy(p)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> greet(id), 100L);
            return;
        }
        giveDaily(p);
    }

    public boolean receivedToday(Player p) {
        return today().toString().equals(data.getString("gifts." + p.getUniqueId()));
    }

    private void giveDaily(Player p) {
        if (receivedToday(p) || Text.isolated(p)) {
            return;
        }
        data.set("gifts." + p.getUniqueId(), today().toString());
        save();
        give(p, today());
    }

    /** Donne un cadeau (test : sans compter le cadeau du jour). Les objets qui ne rentrent pas tombent aux pieds. */
    public void give(Player p, LocalDate day) {
        boolean christmas = day.getMonthValue() == 12 && day.getDayOfMonth() == 25;
        List<Gift> pool = new ArrayList<>(GIFTS);
        java.util.Collections.shuffle(pool, random);
        List<ItemStack> items = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Gift gift : pool.subList(0, christmas ? 5 : 3)) {
            int amount = gift.min() + random.nextInt(gift.max() - gift.min() + 1);
            if (christmas) {
                amount = Math.min(gift.material().getMaxStackSize(), amount * 2);
            }
            items.add(item(gift.material(), amount));
            names.add(amount + " " + (amount > 1 ? gift.many() : gift.one()));
        }
        if (christmas) {
            items.add(new ItemStack(DISCS[random.nextInt(DISCS.length)]));
            names.add("un disque de musique");
        }
        plugin.give(p, items.toArray(ItemStack[]::new));
        p.showTitle(Title.title(Text.mm(christmas ? "<red>★ <white>Joyeux Noël</white> ★" : "<red>★ <white>Cadeau de Noël</white> ★"),
                Text.mm("<gray>Regarde ton inventaire"), Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofMillis(800))));
        Text.send(p, "<prefix><red>★</red> <white>" + (christmas ? "Ton gros cadeau de Noël" : "Ton cadeau du jour") + "</white> <gray>: "
                + Text.escape(String.join(", ", names)) + ".");
        jingle(p);
    }

    private static ItemStack item(Material material, int amount) {
        ItemStack stack = new ItemStack(material, amount);
        if (material == Material.FIREWORK_ROCKET && stack.getItemMeta() instanceof FireworkMeta meta) {
            meta.setPower(1);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** « Vive le vent » sur des cloches, pour un joueur. */
    public void jingle(Player p) {
        for (float[] note : JINGLE) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, note[1]);
                }
            }, 1L + (long) note[0]);
        }
    }

    // ───────────────────────── 25 décembre et Nouvel An ─────────────────────────

    private void christmasDay(ZonedDateTime now) {
        String year = String.valueOf(now.getYear());
        if (year.equals(data.getString("christmas-day"))) {
            return;
        }
        data.set("christmas-day", year);
        save();
        for (Player p : Text.audience()) {
            p.showTitle(Title.title(Text.mm("<red>★ <white>Joyeux Noël</white> ! ★"), Text.mm("<green>Bonnes fêtes à tous sur <server>"),
                    Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofSeconds(1))));
            jingle(p);
        }
        Text.audience().forEach(p -> Text.send(p, "<prefix><red>★</red> <white>Joyeux Noël à tous !</white> <gray>Un gros cadeau vous attend aujourd'hui."));
        plugin.discord().send(DiscordEvent.ANNOUNCE, "🎄 Joyeux Noël !", "Toute l'équipe vous souhaite de bonnes fêtes. Un gros cadeau attend chaque joueur qui se connecte aujourd'hui !");
    }

    private void newYear(ZonedDateTime now) {
        // Compte à rebours des 10 dernières secondes
        if (now.getMonthValue() == 12 && now.getDayOfMonth() == 31 && now.getHour() == 23 && now.getMinute() == 59 && now.getSecond() >= 50) {
            int left = 60 - now.getSecond();
            if (left != lastCountdown) {
                lastCountdown = left;
                for (Player p : Text.audience()) {
                    p.showTitle(Title.title(Text.mm("<gold><bold>" + left), Text.mm("<gray>avant " + (now.getYear() + 1)),
                            Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO)));
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.2f);
                }
            }
            return;
        }
        if (now.getMonthValue() != 1 || now.getDayOfMonth() != 1 || now.getHour() != 0 || now.getMinute() >= 10) {
            return;
        }
        String year = String.valueOf(now.getYear());
        if (year.equals(data.getString("new-year"))) {
            return;
        }
        data.set("new-year", year);
        save();
        lastCountdown = -1;
        for (Player p : Text.audience()) {
            p.showTitle(Title.title(Text.mm("<gold>✦ <white>Bonne année " + year + "</white> ! ✦"), Text.mm("<yellow>Meilleurs vœux de la part de <server>"),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(1))));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
            fireworks(p, 4);
        }
        Text.audience().forEach(p -> Text.send(p, "<prefix><gold>✦</gold> <white>Bonne année " + year + " à tous !"));
        plugin.discord().send(DiscordEvent.ANNOUNCE, "🎆 Bonne année " + year + " !", "Meilleurs vœux à tous, et bon jeu pour cette nouvelle année sur le serveur !");
    }

    /** Feux d'artifice autour d'un joueur, sans dégâts (tirés les uns après les autres). */
    public void fireworks(Player p, int count) {
        Color[] colors = {Color.RED, Color.LIME, Color.WHITE, Color.YELLOW, Color.AQUA, Color.FUCHSIA, Color.ORANGE};
        for (int i = 0; i < count; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) {
                    return;
                }
                double angle = random.nextDouble() * Math.PI * 2;
                Location at = p.getLocation().add(Math.cos(angle) * 6, 1, Math.sin(angle) * 6);
                p.getWorld().spawn(at, Firework.class, fw -> {
                    FireworkMeta meta = fw.getFireworkMeta();
                    meta.addEffect(FireworkEffect.builder()
                            .with(FireworkEffect.Type.values()[random.nextInt(FireworkEffect.Type.values().length)])
                            .withColor(colors[random.nextInt(colors.length)], colors[random.nextInt(colors.length)])
                            .withFade(Color.WHITE).trail(random.nextBoolean()).flicker(random.nextBoolean()).build());
                    meta.setPower(1);
                    fw.setFireworkMeta(meta);
                    fw.getPersistentDataContainer().set(fireworkKey, PersistentDataType.BYTE, (byte) 1);
                });
            }, i * 12L);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFireworkDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Firework fw && fw.getPersistentDataContainer().has(fireworkKey)) {
            event.setCancelled(true);
        }
    }

    /** Jours restants avant Noël (0 le 25, négatif après). */
    public static long daysUntilChristmas(LocalDate d) {
        LocalDate christmas = LocalDate.of(d.getMonthValue() == 1 ? d.getYear() - 1 : d.getYear(), 12, 25);
        return ChronoUnit.DAYS.between(d, christmas);
    }

    /** Pour la commande /noel. */
    public LocalDateTime nextSeasonStart() {
        LocalDate t = today();
        LocalDate start = from().atYear(t.getYear());
        if (start.isBefore(t)) {
            start = start.plusYears(1);
        }
        return start.atStartOfDay();
    }

    // ───────────────────────── Sauvegarde ─────────────────────────

    private void load() {
        File f = new File(plugin.getDataFolder(), FILE);
        data = f.isFile() ? YamlConfiguration.loadConfiguration(f) : new YamlConfiguration();
    }

    private void save() {
        try {
            data.save(new File(plugin.getDataFolder(), FILE));
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer " + FILE + " : " + e.getMessage());
        }
    }
}
