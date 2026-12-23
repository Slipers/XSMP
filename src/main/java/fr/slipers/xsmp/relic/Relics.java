package fr.slipers.xsmp.relic;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.boss.Creature;
import fr.slipers.xsmp.boss.Creatures;
import fr.slipers.xsmp.boss.Fx;
import fr.slipers.xsmp.rig.Rig;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Le butin de l'Arpenteur Spectral : les Éclats d'éclipse, la Faux du Méridien (une arme au modèle 3D, avec un rayon au
 * clic droit) et le trophée, une statuette à poser chez soi. Le trophée posé est un bloc invisible avec son modèle ; on le
 * récupère d'un clic gauche, seulement là où on a le droit de casser.
 */
public final class Relics implements Listener {

    private static final NamespacedKey KIND = new NamespacedKey("xsmp", "relique");
    private static final NamespacedKey WINNER = new NamespacedKey("xsmp", "vainqueur");
    private static final NamespacedKey DATE = new NamespacedKey("xsmp", "date");
    private static final NamespacedKey FACING = new NamespacedKey("xsmp", "sens");
    private static final String SHARD = "eclat";
    private static final String SCYTHE = "faux";
    private static final String TROPHY = "trophee";
    /** Recharge du rayon de la Faux. */
    private static final int BEAM_COOLDOWN = 15 * 20;
    private static final double BEAM_RANGE = 14;
    private static final double BEAM_DAMAGE = 9;

    private final XSMPPlugin plugin;
    private final NamespacedKey scytheRecipe;
    private final NamespacedKey trophyRecipe;

    public Relics(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.scytheRecipe = new NamespacedKey(plugin, "faux_du_meridien");
        this.trophyRecipe = new NamespacedKey(plugin, "trophee_arpenteur");
    }

    public void start() {
        Bukkit.removeRecipe(scytheRecipe);
        Bukkit.removeRecipe(trophyRecipe);
        RecipeChoice shard = new RecipeChoice.ExactChoice(shards(1));
        ShapedRecipe s = new ShapedRecipe(scytheRecipe, scythe());
        s.shape("EEE", "E H", " B ");
        s.setIngredient('E', shard);
        s.setIngredient('H', Material.NETHERITE_HOE);
        s.setIngredient('B', Material.BREEZE_ROD);
        Bukkit.addRecipe(s);
        ShapedRecipe t = new ShapedRecipe(trophyRecipe, trophy(null));
        t.shape(" E ", "EAE", "DDD");
        t.setIngredient('E', shard);
        t.setIngredient('A', Material.AMETHYST_BLOCK);
        t.setIngredient('D', Material.POLISHED_DEEPSLATE);
        Bukkit.addRecipe(t);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.discoverRecipes(List.of(scytheRecipe, trophyRecipe));
        }
    }

    public void shutdown() {
        Bukkit.removeRecipe(scytheRecipe);
        Bukkit.removeRecipe(trophyRecipe);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        event.getPlayer().discoverRecipes(List.of(scytheRecipe, trophyRecipe));
    }

    // ───────────────────────────── Objets ─────────────────────────────

    private static void mark(ItemMeta m, String kind) {
        m.getPersistentDataContainer().set(KIND, PersistentDataType.STRING, kind);
    }

    public static ItemStack shards(int amount) {
        ItemStack i = new ItemStack(Material.ECHO_SHARD, amount);
        ItemMeta m = i.getItemMeta();
        m.itemName(Text.mm("<#7fe9ff>Éclat d'éclipse"));
        m.lore(List.of(Text.noItalic(Text.mm("<gray>Tombé de l'Arpenteur Spectral")), Text.noItalic(Text.mm("<dark_gray>Sert à forger la Faux et le trophée"))));
        m.setEnchantmentGlintOverride(true);
        mark(m, SHARD);
        i.setItemMeta(m);
        return i;
    }

    public static ItemStack scythe() {
        ItemStack i = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta m = i.getItemMeta();
        m.itemName(Text.mm("<gradient:#7fe9ff:#c79bff>Faux du Méridien</gradient>"));
        m.setItemModel(new NamespacedKey("xsmp", "objet/faux/root"));
        m.lore(List.of(Text.noItalic(Text.mm("<gray>Clic droit : <white>rayon du Méridien")), Text.noItalic(Text.mm("<dark_gray>L'arme de l'Arpenteur Spectral"))));
        m.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(new NamespacedKey("minecraft", "base_attack_damage"), 8, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        m.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(new NamespacedKey("minecraft", "base_attack_speed"), -2.6, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        m.addAttributeModifier(Attribute.ENTITY_INTERACTION_RANGE, new AttributeModifier(new NamespacedKey("xsmp", "allonge"), 0.75, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        mark(m, SCYTHE);
        i.setItemMeta(m);
        return i;
    }

    /** Le trophée ; {@code winner} : gravé dessus avec la date du jour (null : fabriqué). */
    public static ItemStack trophy(String winner) {
        return trophy(winner, winner == null ? null : LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH)));
    }

    private static ItemStack trophy(String winner, String date) {
        ItemStack i = new ItemStack(Material.BARRIER);
        ItemMeta m = i.getItemMeta();
        m.itemName(Text.mm("<gradient:#7fe9ff:#c79bff>Trophée de l'Arpenteur</gradient>"));
        m.setItemModel(new NamespacedKey("xsmp", "objet/trophee/root"));
        List<Component> lore = new ArrayList<>();
        if (winner != null) {
            lore.add(Text.noItalic(Text.mm("<gray>Vaincu par <white>" + Text.escape(winner))));
            lore.add(Text.noItalic(Text.mm("<gray>le " + date)));
            m.getPersistentDataContainer().set(WINNER, PersistentDataType.STRING, winner);
            m.getPersistentDataContainer().set(DATE, PersistentDataType.STRING, date);
        }
        lore.add(Text.noItalic(Text.mm("<dark_gray>À poser chez toi")));
        m.lore(lore);
        mark(m, TROPHY);
        i.setItemMeta(m);
        return i;
    }

    /**
     * Le butin de l'Arpenteur vaincu au rituel : à chacun son trophée gravé et des éclats, et une fois sur trois sa Faux
     * pour l'un d'eux. Donné en main propre (posé devant l'autel, pour lui seul, si son sac est plein ou s'il est mort).
     */
    public void spoils(List<Player> victors, Location altar) {
        if (victors.isEmpty()) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Player lucky = r.nextInt(3) == 0 ? victors.get(r.nextInt(victors.size())) : null;
        for (Player p : victors) {
            int n = r.nextInt(4, 7);
            List<ItemStack> loot = new ArrayList<>(List.of(trophy(p.getName()), shards(n)));
            if (p == lucky) {
                loot.add(scythe());
            }
            for (ItemStack i : loot) {
                for (ItemStack left : p.isDead() ? List.of(i) : p.getInventory().addItem(i).values()) {
                    altar.getWorld().dropItem(altar, left, d -> {
                        d.setOwner(p.getUniqueId());
                        d.setVelocity(new Vector(r.nextDouble(-0.12, 0.12), 0.25, r.nextDouble(-0.12, 0.12)));
                    });
                }
            }
            Text.send(p, "<prefix><gray>Butin de l'Arpenteur : <#7fe9ff>son trophée</#7fe9ff>, <#7fe9ff>" + n + " éclats d'éclipse</#7fe9ff>"
                    + (p == lucky ? " et <gradient:#7fe9ff:#c79bff>la Faux du Méridien</gradient> !" : "."));
            p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.1f);
        }
    }

    private static String kind(ItemStack i) {
        return i == null || i.isEmpty() || !i.hasItemMeta() ? null : i.getItemMeta().getPersistentDataContainer().get(KIND, PersistentDataType.STRING);
    }

    public static boolean isScythe(ItemStack i) {
        return SCYTHE.equals(kind(i));
    }

    public static boolean isTrophy(ItemStack i) {
        return TROPHY.equals(kind(i));
    }

    public static boolean isShard(ItemStack i) {
        return SHARD.equals(kind(i));
    }

    /** Un éclat d'éclipse n'est pas un éclat d'écho : il ne sert pas aux recettes du jeu. */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent event) {
        if (event.getRecipe() == null || !(event.getRecipe() instanceof org.bukkit.Keyed k) || k.getKey().equals(scytheRecipe) || k.getKey().equals(trophyRecipe)) {
            return;
        }
        for (ItemStack i : event.getInventory().getMatrix()) {
            if (isShard(i) || isTrophy(i)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    // ───────────────────────────── Rayon de la Faux ─────────────────────────────

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK
                || !isScythe(p.getInventory().getItemInMainHand()) || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        if (event.getClickedBlock() != null && event.getClickedBlock().getType().isInteractable() && !p.isSneaking()) {
            return;
        }
        if (p.getCooldown(Material.NETHERITE_SWORD) > 0 || p.getCooldown(p.getInventory().getItemInMainHand()) > 0) {
            return;
        }
        p.setCooldown(p.getInventory().getItemInMainHand(), BEAM_COOLDOWN);
        beam(p);
    }

    private void beam(Player p) {
        Location eye = p.getEyeLocation();
        World w = eye.getWorld();
        Vector dir = eye.getDirection();
        RayTraceResult wall = w.rayTraceBlocks(eye, dir, BEAM_RANGE, FluidCollisionMode.NEVER, true);
        double reach = wall == null ? BEAM_RANGE : wall.getHitPosition().distance(eye.toVector());
        Vector from = eye.toVector().add(dir.clone().multiply(0.8)).add(new Vector(0, -0.25, 0));
        Vector to = eye.toVector().add(dir.clone().multiply(reach));
        Fx.line(w, from, to, Fx.dust(0x7fe9ff, 1.6), 0.22);
        Fx.line(w, from, to, Fx.dust(0xffffff, 0.7), 0.3);
        w.spawnParticle(Particle.END_ROD, to.toLocation(w), 14, 0.15, 0.15, 0.15, 0.08);
        w.playSound(eye, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.5f, 1.7f);
        w.playSound(eye, Sound.ITEM_TRIDENT_RETURN, 1f, 0.7f);
        p.swingMainHand();
        for (Entity e : w.getNearbyEntities(eye, reach + 2, reach + 2, reach + 2, e -> e instanceof LivingEntity && e != p && !e.isDead())) {
            Vector c = e.getBoundingBox().getCenter().subtract(eye.toVector());
            double along = c.dot(dir);
            double wide = 0.55 + Math.max(e.getBoundingBox().getWidthX(), e.getHeight()) / 2;
            if (along > 0 && along < reach + 0.5 && c.subtract(dir.clone().multiply(along)).length() < wide) {
                Creature boss = Creatures.of(e);
                if (boss != null) {
                    ((LivingEntity) e).setNoDamageTicks(0);
                }
                ((LivingEntity) e).damage(BEAM_DAMAGE, p);
            }
        }
    }

    // ───────────────────────────── Trophée posé ─────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (!isTrophy(item)) {
            return;
        }
        Block b = event.getBlockPlaced();
        ItemStack one = item.asOne();
        float yaw = Math.round((event.getPlayer().getLocation().getYaw() + 180) / 45f) * 45f;
        // Un tick après : la pose est alors sûre (un autre plugin peut encore la reprendre)
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (b.getType() == Material.BARRIER) {
                stand(b, one, yaw);
            }
        });
        b.getWorld().playSound(b.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_DEEPSLATE_TILES_PLACE, 1f, 0.8f);
        b.getWorld().playSound(b.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.7f);
    }

    private void stand(Block b, ItemStack item, float yaw) {
        b.getWorld().spawn(b.getLocation().add(0.5, 0, 0.5), ItemDisplay.class, d -> {
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setBrightness(null);
            d.setViewRange(0.8f);
            d.setDisplayWidth(1.2f);
            d.setDisplayHeight(1.6f);
            // Un objet affiché est retourné d'un demi-tour par le jeu
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotationY((float) Math.toRadians(-yaw) + (float) Math.PI * 2), new Vector3f(1, 1, 1), new Quaternionf()));
            PersistentDataContainer c = d.getPersistentDataContainer();
            c.set(KIND, PersistentDataType.STRING, TROPHY);
            c.set(FACING, PersistentDataType.FLOAT, yaw);
        });
    }

    private static ItemDisplay at(Block b) {
        for (Entity e : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 0.5, 0.5), 0.6, 0.8, 0.6)) {
            if (e instanceof ItemDisplay d && TROPHY.equals(d.getPersistentDataContainer().get(KIND, PersistentDataType.STRING))
                    && d.getLocation().getBlockX() == b.getX() && d.getLocation().getBlockY() == b.getY() && d.getLocation().getBlockZ() == b.getZ()) {
                return d;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClick(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (b == null || b.getType() != Material.BARRIER || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        ItemDisplay d = at(b);
        if (d == null) {
            return;
        }
        Player p = event.getPlayer();
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            if (p.isSneaking() && !p.getInventory().getItemInMainHand().isEmpty()) {
                return; // il pose un bloc contre
            }
            event.setCancelled(true);
            show(p, d);
            return;
        }
        if (event.getAction() != Action.LEFT_CLICK_BLOCK || p.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        event.setCancelled(true);
        BlockBreakEvent check = new BlockBreakEvent(b, p);
        check.setDropItems(false);
        check.setExpToDrop(0);
        if (!check.callEvent()) {
            return;
        }
        take(b, d, true);
    }

    /** Clic droit : qui l'a gagné, et un souvenir du combat. */
    private void show(Player p, ItemDisplay d) {
        PersistentDataContainer c = d.getItemStack().getItemMeta().getPersistentDataContainer();
        String winner = c.get(WINNER, PersistentDataType.STRING);
        p.sendActionBar(Text.mm(winner == null ? "<#7fe9ff>L'Arpenteur Spectral" : "<#7fe9ff>L'Arpenteur Spectral</#7fe9ff> <gray>— vaincu par <white>" + Text.escape(winner) + "</white> le " + c.get(DATE, PersistentDataType.STRING)));
        Location l = d.getLocation().add(0, 0.8, 0);
        l.getWorld().spawnParticle(Particle.REVERSE_PORTAL, l, 24, 0.2, 0.4, 0.2, 0.04);
        l.getWorld().playSound(l, Sound.ENTITY_VEX_AMBIENT, 0.8f, 0.5f);
    }

    private void take(Block b, ItemDisplay d, boolean drop) {
        ItemStack item = d.getItemStack().asOne();
        d.remove();
        b.setType(Material.AIR);
        Location l = b.getLocation().add(0.5, 0.4, 0.5);
        b.getWorld().playSound(l, Sound.BLOCK_DEEPSLATE_TILES_BREAK, 1f, 0.9f);
        if (drop) {
            b.getWorld().dropItemNaturally(l, item);
        }
    }

    /** En créatif, le bloc se casse d'un coup : son modèle part avec. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (event.getBlock().getType() == Material.BARRIER && event.getPlayer().getGameMode() == GameMode.CREATIVE) {
            ItemDisplay d = at(event.getBlock());
            if (d != null) {
                take(event.getBlock(), d, false);
            }
        }
    }

    /** Pour les essais et l'affichage : l'objet du pack de la faux. */
    public static ItemStack scythePicture() {
        return Rig.item("objet/faux/root", null);
    }

    static Display.Brightness bright() {
        return new Display.Brightness(15, 15);
    }
}
