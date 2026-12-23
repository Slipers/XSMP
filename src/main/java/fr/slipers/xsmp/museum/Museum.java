package fr.slipers.xsmp.museum;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Fx;
import fr.slipers.xsmp.doom.DoomPiece;
import fr.slipers.xsmp.relic.Relics;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Le musée du serveur : une vitrine par objet rare, avec le nom du premier qui l'a eu en main et le jour. Tant que
 * personne ne l'a trouvé, on n'en voit que l'ombre. Les découvertes sont dans musee.yml ; la salle est une des salles à
 * visiter du monde des donjons ({@link fr.slipers.xsmp.dungeon.Halls}).
 */
public final class Museum {

    /** Une pièce de la collection. {@code size} : sa taille dans la vitrine. */
    private record Rarity(String key, String label, Material type, Supplier<ItemStack> look, Predicate<ItemStack> is, float size) {
        static Rarity of(String label, Material type) {
            return new Rarity(type.name().toLowerCase(Locale.ROOT), label, type, () -> new ItemStack(type), i -> !Relics.isScythe(i) && !Relics.isTrophy(i) && !Relics.isShard(i) && DoomPiece.of(i) == null, 0.8f);
        }
    }

    public record Find(UUID id, String name, String date) {
    }

    private static final List<Rarity> ALL = List.of(
            Rarity.of("Œuf de dragon", Material.DRAGON_EGG),
            Rarity.of("Élytres", Material.ELYTRA),
            Rarity.of("Étoile du Nether", Material.NETHER_STAR),
            Rarity.of("Lingot de netherite", Material.NETHERITE_INGOT),
            Rarity.of("Trident", Material.TRIDENT),
            Rarity.of("Masse", Material.MACE),
            Rarity.of("Cœur de la mer", Material.HEART_OF_THE_SEA),
            Rarity.of("Pomme dorée enchantée", Material.ENCHANTED_GOLDEN_APPLE),
            Rarity.of("Totem d'immortalité", Material.TOTEM_OF_UNDYING),
            Rarity.of("Noyau lourd", Material.HEAVY_CORE),
            Rarity.of("Tête de dragon", Material.DRAGON_HEAD),
            Rarity.of("Tête de wither squelette", Material.WITHER_SKELETON_SKULL),
            Rarity.of("Œuf de renifleur", Material.SNIFFER_EGG),
            Rarity.of("Balise", Material.BEACON),
            Rarity.of("Ornement « Silence »", Material.SILENCE_ARMOR_TRIM_SMITHING_TEMPLATE),
            Rarity.of("Amélioration en netherite", Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
            Rarity.of("Disque « Pigstep »", Material.MUSIC_DISC_PIGSTEP),
            Rarity.of("Boussole de récupération", Material.RECOVERY_COMPASS),
            new Rarity("trophee_arpenteur", "Trophée de l'Arpenteur", Material.BARRIER, () -> Relics.trophy(null), Relics::isTrophy, 1f),
            new Rarity("faux_du_meridien", "Faux du Méridien", Material.NETHERITE_SWORD, Relics::scythe, Relics::isScythe, 0.7f),
            new Rarity("fragment_doom", "Fragment de Doom", Material.ECHO_SHARD, () -> fr.slipers.xsmp.doom.Doom.fragments(1), fr.slipers.xsmp.doom.Doom::isFragment, 1f),
            new Rarity("masque_doom", "Masque de Doom", Material.NETHERITE_HELMET, () -> DoomPiece.MASQUE.make(true), i -> DoomPiece.of(i) == DoomPiece.MASQUE, 1.1f));

    private static final int REWARD = 150;

    private final XSMPPlugin plugin;
    private final File file;
    private final Map<String, Find> finds = new HashMap<>();
    /** Ce qui reste à trouver, par type d'objet. */
    private final Map<Material, List<Rarity>> wanted = new HashMap<>();
    private final List<ItemDisplay> items = new ArrayList<>();
    private final List<TextDisplay> texts = new ArrayList<>();
    private Location origin;
    private BukkitTask task;
    private int ticks;

    public Museum(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "musee.yml");
    }

    public void start() {
        YamlConfiguration y = file.isFile() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        ConfigurationSection all = y.getConfigurationSection("objets");
        if (all != null) {
            for (String k : all.getKeys(false)) {
                finds.put(k, new Find(UUID.fromString(all.getString(k + ".id", new UUID(0, 0).toString())), all.getString(k + ".nom", "?"), all.getString(k + ".date", "?")));
            }
        }
        want();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::look, 100L, 60L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        close();
    }

    private void want() {
        wanted.clear();
        for (Rarity r : ALL) {
            if (!finds.containsKey(r.key())) {
                wanted.computeIfAbsent(r.type(), k -> new ArrayList<>()).add(r);
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        finds.forEach((k, f) -> {
            y.set("objets." + k + ".id", f.id().toString());
            y.set("objets." + k + ".nom", f.name());
            y.set("objets." + k + ".date", f.date());
        });
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("musee.yml : " + e.getMessage());
        }
    }

    // ───────────────────────────── Découvertes ─────────────────────────────

    /** Un objet encore jamais trouvé dans l'inventaire de quelqu'un ? (Survie seulement.) */
    private void look() {
        if (wanted.isEmpty()) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getGameMode() != GameMode.SURVIVAL || plugin.applications().isWaiting(p)) {
                continue;
            }
            for (ItemStack i : p.getInventory().getContents()) {
                List<Rarity> list = i == null ? null : wanted.get(i.getType());
                if (list == null) {
                    continue;
                }
                for (Rarity r : list) {
                    if (r.is().test(i)) {
                        found(p, r);
                        return; // la liste vient de changer : la suite au prochain passage
                    }
                }
            }
        }
    }

    private void found(Player p, Rarity r) {
        finds.put(r.key(), new Find(p.getUniqueId(), p.getName(), LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH))));
        want();
        save();
        plugin.cosmetics().gain(p.getUniqueId(), p.getName(), REWARD, "musée");
        plugin.factions().bonus(p, 25, "musée");
        p.showTitle(Title.title(Text.mm("<#ffd35c>Première découverte"), Text.mm("<white>" + r.label() + " <gray>· ton nom entre au musée"),
                Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(3000), Duration.ofMillis(700))));
        p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.1f);
        for (Player o : Bukkit.getOnlinePlayers()) {
            Text.send(o, "<prefix><#ffd35c>" + Text.escape(p.getName()) + "</#ffd35c> <gray>est le premier à trouver :</gray> <white>" + r.label()
                    + "</white> <click:run_command:'/musee'><hover:show_text:'<gray>Visiter'><#ffd35c>[Musée]</#ffd35c></hover></click>");
        }
        if (origin != null) {
            show();
        }
    }

    public int size() {
        return ALL.size();
    }

    public int foundCount() {
        return (int) ALL.stream().filter(r -> finds.containsKey(r.key())).count();
    }

    /** Combien de fois son nom est au musée. */
    public int countOf(UUID id) {
        return (int) finds.values().stream().filter(f -> f.id().equals(id)).count();
    }

    // ───────────────────────────── La salle ─────────────────────────────

    private IntFunction<double[]> spot;

    /** La salle s'ouvre : les objets dans leurs vitrines. {@code at} : le milieu (x, z) de la vitrine n. */
    public void open(Location origin, IntFunction<double[]> at) {
        this.origin = origin;
        this.spot = at;
        show();
    }

    private void show() {
        items.forEach(Entity::remove);
        texts.forEach(Entity::remove);
        items.clear();
        texts.clear();
        for (int n = 0; n < ALL.size(); n++) {
            Rarity r = ALL.get(n);
            Find f = finds.get(r.key());
            double[] at = spot.apply(n);
            Location l = origin.clone().add(at[0], 1.62, at[1]);
            float size = r.size();
            items.add(l.getWorld().spawn(l, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(r.look().get());
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
                d.setBrightness(f == null ? new Display.Brightness(0, 0) : new Display.Brightness(15, 15));
                d.setInterpolationDuration(20);
                d.setTransformation(new Transformation(new Vector3f(0, -0.27f, 0), new Quaternionf(), new Vector3f(size * 1.5f, size * 1.5f, size * 1.5f), new Quaternionf()));
            }));
            texts.add(l.getWorld().spawn(l.clone().add(0, 1.12, 0), TextDisplay.class, t -> {
                t.setPersistent(false);
                t.setBillboard(Display.Billboard.VERTICAL);
                t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                t.setShadowed(true);
                t.setBrightness(new Display.Brightness(15, 15));
                t.setViewRange(0.5f);
                t.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.58f, 0.58f, 0.58f), new Quaternionf()));
                t.text(Text.mm(f == null ? "<#d8c48a>? ? ?\n<gray>Personne ne l'a encore trouvé"
                        : "<#ffd35c><bold>" + r.label() + "</bold>\n<white>" + Text.escape(f.name()) + "\n<gray>" + f.date()));
            }));
        }
    }

    public void close() {
        items.forEach(Entity::remove);
        texts.forEach(Entity::remove);
        items.clear();
        texts.clear();
        origin = null;
    }

    /** Les objets tournent lentement. */
    public void tick() {
        ticks++;
        if (ticks % 20 != 0) {
            return;
        }
        double a = ticks / 20.0 * 0.5;
        for (int n = 0; n < items.size(); n++) {
            ItemDisplay d = items.get(n);
            if (!d.isValid()) {
                continue;
            }
            Transformation t = d.getTransformation();
            d.setInterpolationDelay(0);
            d.setTransformation(new Transformation(t.getTranslation(), new Quaternionf().rotationY((float) (a + n * 0.4)), t.getScale(), new Quaternionf()));
            if (n % 4 == ticks / 20 % 4 && finds.containsKey(ALL.get(n).key())) {
                d.getWorld().spawnParticle(Particle.DUST, d.getLocation(), 2, 0.25, 0.3, 0.25, 0, Fx.dust(0xffd35c, 0.6));
            }
        }
    }

    public boolean touch(Player p, Entity e) {
        return false;
    }
}
