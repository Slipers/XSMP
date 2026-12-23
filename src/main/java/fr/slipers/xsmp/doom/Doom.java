package fr.slipers.xsmp.doom;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.dungeon.Difficulty;
import fr.slipers.xsmp.dungeon.DungeonRun;
import fr.slipers.xsmp.dungeon.Lair;
import fr.slipers.xsmp.dungeon.Loadout;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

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
import java.util.concurrent.ThreadLocalRandom;

/**
 * L'histoire de Doom, au SMP. Un premier fragment tombe à la première victoire en donjon (le journal s'ouvre) ; puis trois
 * reliques, une par donjon, derrière trois sceaux cachés ; elles ouvrent la salle du trône et sa forge, où quarante
 * fragments et une armure en netherite font l'armure de Doom ; l'épreuve de la Citadelle la réveille, avec ses pouvoirs
 * ({@link DoomPowers}). Où en est chacun : doom.yml.
 */
public final class Doom implements Listener {

    private static final String SHARD = "fragment";

    private final XSMPPlugin plugin;
    private final File file;
    private final Map<UUID, Story> stories = new HashMap<>();
    private final DoomPowers powers;

    public Doom(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "doom.yml");
        this.powers = new DoomPowers(plugin, this);
    }

    public DoomPowers powers() {
        return powers;
    }

    public void start() {
        load();
        powers.start();
        Bukkit.getOnlinePlayers().forEach(this::refresh);
    }

    public void shutdown() {
        powers.shutdown();
        save();
    }

    // ───────────────────────────── Enregistrement ─────────────────────────────

    private void load() {
        stories.clear();
        YamlConfiguration y = file.isFile() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        ConfigurationSection all = y.getConfigurationSection("joueurs");
        if (all == null) {
            return;
        }
        for (String id : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(id);
            if (s == null) {
                continue;
            }
            Story st = new Story(UUID.fromString(id), s.getString("nom", "?"));
            st.found = s.getInt("fragments");
            st.begun = s.getString("debut");
            st.awake = s.getString("eveil");
            for (String r : s.getStringList("reliques")) {
                Lair l = Lair.parse(r);
                if (l != null) {
                    st.relics.add(l);
                }
            }
            for (String r : s.getStringList("pieces")) {
                for (DoomPiece p : DoomPiece.values()) {
                    if (p.key().equals(r)) {
                        st.forged.add(p);
                    }
                }
            }
            stories.put(st.id, st);
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Story s : stories.values()) {
            String k = "joueurs." + s.id + ".";
            y.set(k + "nom", s.name);
            y.set(k + "debut", s.begun);
            y.set(k + "fragments", s.found);
            y.set(k + "reliques", s.relics.stream().map(Lair::key).toList());
            y.set(k + "pieces", s.forged.stream().map(DoomPiece::key).toList());
            y.set(k + "eveil", s.awake);
        }
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("doom.yml : " + e.getMessage());
        }
    }

    private static String today() {
        return LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH));
    }

    /** Où il en est (jamais null). */
    public Story story(UUID id) {
        Story s = stories.get(id);
        return s != null ? s : new Story(id, "?");
    }

    private Story open(Player p) {
        Story s = stories.computeIfAbsent(p.getUniqueId(), id -> new Story(id, p.getName()));
        s.name = p.getName();
        return s;
    }

    public boolean awake(UUID id) {
        Story s = stories.get(id);
        return s != null && s.awake();
    }

    // ───────────────────────────── Objets ─────────────────────────────

    public static ItemStack fragments(int amount) {
        ItemStack i = new ItemStack(Material.ECHO_SHARD, amount);
        ItemMeta m = i.getItemMeta();
        m.itemName(Text.mm("<gradient:#3dff8e:#e2c46a>Fragment de Doom</gradient>"));
        m.setItemModel(new NamespacedKey("xsmp", "objet/fragment_doom/root"));
        m.lore(List.of(Text.noItalic(Text.mm("<gray>Un morceau de son armure, encore tiède")), Text.noItalic(Text.mm("<dark_gray>/doom pour lire son journal"))));
        m.getPersistentDataContainer().set(DoomPiece.KIND, PersistentDataType.STRING, SHARD);
        i.setItemMeta(m);
        return i;
    }

    public static boolean isFragment(ItemStack i) {
        return i != null && !i.isEmpty() && i.getType() == Material.ECHO_SHARD && i.hasItemMeta()
                && SHARD.equals(i.getItemMeta().getPersistentDataContainer().get(DoomPiece.KIND, PersistentDataType.STRING));
    }

    /** Un objet de l'histoire de Doom, qui ne sert à aucune recette du jeu. */
    private static boolean ours(ItemStack i) {
        return i != null && !i.isEmpty() && i.hasItemMeta() && i.getItemMeta().getPersistentDataContainer().has(DoomPiece.KIND);
    }

    /** Ses fragments, dans son inventaire. */
    public static int count(Player p) {
        int n = 0;
        for (ItemStack i : p.getInventory().getStorageContents()) {
            if (isFragment(i)) {
                n += i.getAmount();
            }
        }
        return isFragment(p.getInventory().getItemInOffHand()) ? n + p.getInventory().getItemInOffHand().getAmount() : n;
    }

    private static void take(Player p, int amount) {
        ItemStack[] all = p.getInventory().getContents();
        for (int i = 0; i < all.length && amount > 0; i++) {
            if (isFragment(all[i])) {
                int n = Math.min(amount, all[i].getAmount());
                amount -= n;
                all[i].setAmount(all[i].getAmount() - n);
                p.getInventory().setItem(i, all[i].getAmount() <= 0 ? null : all[i]);
            }
        }
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack i : event.getInventory().getMatrix()) {
            if (ours(i)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        if (event.getBlock().getState(false) instanceof InventoryHolder h) {
            Inventory inv = h.getInventory();
            for (ItemStack i : inv.getContents()) {
                if (ours(i)) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    // ───────────────────────────── Pièces portées ─────────────────────────────

    /** Les pièces portées s'éveillent sur celui qui a passé l'épreuve, et se rendorment sur un autre. */
    public void refresh(Player p) {
        // Incomplète, elle ne fait que protéger : il faut les quatre pièces sur lui pour que l'éveil compte
        boolean full = awake(p.getUniqueId()) && wearsAll(p);
        EntityEquipment e = p.getEquipment();
        for (DoomPiece d : DoomPiece.values()) {
            ItemStack i = e.getItem(d.slot);
            if (DoomPiece.of(i) == d && DoomPiece.lit(i) != full) {
                d.dress(i, full);
                e.setItem(d.slot, i, true);
            }
        }
    }

    /** Il porte les quatre pièces. */
    public static boolean wearsAll(Player p) {
        EntityEquipment e = p.getEquipment();
        for (DoomPiece d : DoomPiece.values()) {
            if (DoomPiece.of(e.getItem(d.slot)) != d) {
                return false;
            }
        }
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
    }

    // ───────────────────────────── Fragments et reliques ─────────────────────────────

    /** Combien de fragments pour cette victoire (tiré au sort). {@code first} : sa toute première, qui lance l'histoire. */
    public int drop(DungeonRun.Settings s, boolean first) {
        int size = s.endless() || s.rounds() <= 5 ? 0 : s.rounds() <= 10 ? 1 : 2;
        double[] odds = switch (s.difficulty()) {
            case FACILE -> new double[]{0, 0, 0};
            case NORMAL -> new double[]{0.35, 0.6, 1};
            case DIFFICILE -> new double[]{0.7, 1, 1.5};
            case CAUCHEMAR -> new double[]{1, 1.5, 2.5};
        };
        double n = odds[size] * Math.max(0, plugin.getConfig().getInt("doom.chance-fragments", 100)) / 100;
        int whole = (int) n;
        if (ThreadLocalRandom.current().nextDouble() < n - whole) {
            whole++;
        }
        return first ? Math.max(1, whole) : whole;
    }

    /** Il vient de recevoir des fragments. Le premier de tous ouvre l'histoire. */
    public void found(Player p, int n) {
        if (n <= 0) {
            return;
        }
        Story s = open(p);
        s.found += n;
        boolean first = s.begun == null;
        if (first) {
            s.begun = today();
        }
        save();
        if (first) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> chapter(p, 1, "<gray>Un morceau d'armure vibre dans ta main. <click:run_command:'/doom journal'><hover:show_text:'<green>Ouvrir'><#3dff8e>[Lire le journal]</#3dff8e></hover></click>"), 90L);
        }
    }

    /** Il cherche encore la relique de ce lieu. */
    public boolean seeks(UUID id, Lair lair) {
        Story s = stories.get(id);
        return s != null && s.begun() && Lair.OPEN.contains(lair) && !s.has(lair);
    }

    /** L'objet montré pour cette relique (elle ne se perd pas : elle est à lui pour toujours). */
    public static ItemStack relic(Lair l) {
        return fr.slipers.xsmp.rig.Rig.item("objet/relique_" + l.key() + "/root", null);
    }

    public static String relicName(Lair l) {
        return switch (l) {
            case CARRIERE -> "L'Œil d'améthyste";
            case CRYPTE -> "Le Sceau des morts";
            case FONDERIE -> "Le Cœur ardent";
            default -> "?";
        };
    }

    /** Les trois sceaux de ce lieu sont touchés et le coffre ouvert : la relique est à lui. */
    public void grant(Player p, Lair lair) {
        Story s = open(p);
        if (!s.relics.add(lair)) {
            return;
        }
        save();
        int n = s.relics.size();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            title(p, "<" + lair.color + ">" + relicName(lair), "<gray>Relique <white>" + n + "</white> sur 3");
            p.playSound(p, Sound.BLOCK_END_PORTAL_FRAME_FILL, 1f, 0.6f);
            p.playSound(p, Sound.BLOCK_BELL_RESONATE, 1f, 0.7f);
        }, 70L);
        if (n == Lair.OPEN.size()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> chapter(p, 3, "<gray>Les trois reliques ouvrent une porte. <click:run_command:'/doom trone'><hover:show_text:'<green>Y aller'><#3dff8e>[Salle du trône]</#3dff8e></hover></click>"), 170L);
        }
    }

    // ───────────────────────────── Forge ─────────────────────────────

    /** La pièce en netherite qui servira : celle qu'il porte, sinon la première de son inventaire (-1 : aucune). */
    private static int own(Player p, DoomPiece piece) {
        int worn = switch (piece) {
            case BOTTES -> 36;
            case JAMBIERES -> 37;
            case PLASTRON -> 38;
            case MASQUE -> 39;
        };
        ItemStack[] all = p.getInventory().getContents();
        for (int i = -1; i < all.length; i++) {
            ItemStack s = all[i < 0 ? worn : i];
            if (s != null && s.getType() == piece.base && !ours(s)) {
                return i < 0 ? worn : i;
            }
        }
        return -1;
    }

    public static boolean hasBase(Player p, DoomPiece piece) {
        return own(p, piece) >= 0;
    }

    /** Pourquoi il ne peut pas forger cette pièce (null : il peut). */
    public String cannotForge(Player p, DoomPiece piece) {
        if (!story(p.getUniqueId()).relics.containsAll(Lair.OPEN)) {
            return "La forge ne te répond pas encore.";
        }
        int missing = piece.cost - count(p);
        if (missing > 0) {
            return "Il te manque " + missing + (missing > 1 ? " fragments" : " fragment") + " de Doom.";
        }
        return hasBase(p, piece) ? null : "Apporte " + (piece == DoomPiece.PLASTRON || piece == DoomPiece.MASQUE ? "un " : "des ") + piece.wants + " en netherite.";
    }

    /** Forge cette pièce sur la sienne, là où elle est. Renvoie la raison si c'est impossible. */
    public String forge(Player p, DoomPiece piece) {
        String no = cannotForge(p, piece);
        if (no != null) {
            return no;
        }
        int at = own(p, piece);
        ItemStack i = p.getInventory().getItem(at);
        take(p, piece.cost);
        Story s = open(p);
        piece.dress(i, false);
        p.getInventory().setItem(at, i);
        boolean done = s.forged.add(piece) && s.forged.size() == DoomPiece.values().length;
        save();
        p.saveData(); // l'objet et l'histoire vont ensemble
        if (done && !s.awake()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> chapter(p, 4, "<gray>L'armure est complète, mais elle dort. Porte-la et approche du trône."), 130L);
        }
        return null;
    }

    // ───────────────────────────── Épreuve ─────────────────────────────

    /** Ouvre la Citadelle de Doom. Renvoie la raison si c'est impossible. */
    public String trial(Player p) {
        Story s = story(p.getUniqueId());
        if (s.chapter() < 4) {
            return "Il faut d'abord forger les quatre pièces de l'armure de Doom.";
        }
        if (!wearsAll(p)) {
            return "Porte les quatre pièces de l'armure de Doom.";
        }
        return plugin.dungeons().create(p, new DungeonRun.Settings(Lair.CITADELLE, 10, Difficulty.CAUCHEMAR, Loadout.PERSO), List.of());
    }

    /** Il a vaincu la Citadelle : s'il porte l'armure complète, elle s'éveille. */
    public void triumph(Player p) {
        Story s = open(p);
        if (s.awake() || s.forged.size() < DoomPiece.values().length || !wearsAll(p)) {
            return;
        }
        s.awake = today();
        save();
        Bukkit.getScheduler().runTaskLater(plugin, () -> awaken(p), 80L);
    }

    private void awaken(Player p) {
        if (!p.isOnline()) {
            return;
        }
        refresh(p);
        p.saveData();
        powers.awaken(p);
        p.showTitle(Title.title(Text.mm("<gradient:#3dff8e:#e2c46a><bold>DOOM</bold></gradient>"), Text.mm("<gray>L'armure t'a reconnu"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(3600), Duration.ofMillis(900))));
        for (Player o : Bukkit.getOnlinePlayers()) {
            o.playSound(o, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.7f, 0.6f);
            Text.send(o, "<prefix><gradient:#3dff8e:#e2c46a>" + Text.escape(p.getName()) + " est devenu Doom.</gradient>");
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> chapter(p, 5, "<gray>Tes pouvoirs : <click:run_command:'/doom'><hover:show_text:'<green>Voir'><#3dff8e>[Armure de Doom]</#3dff8e></hover></click>"), 120L);
    }

    // ───────────────────────────── Récit ─────────────────────────────

    private void chapter(Player p, int n, String line) {
        if (!p.isOnline()) {
            return;
        }
        title(p, "<#3dff8e>" + Story.CHAPTERS[n - 1], "<gray>Doom · chapitre " + n);
        p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 0.9f, 0.5f);
        p.playSound(p, Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 0.7f);
        p.spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), 40, 0.6, 0.8, 0.6, 0, fr.slipers.xsmp.boss.Fx.dust(0x3dff8e, 1.1));
        Text.send(p, "<prefix>" + line);
    }

    private static void title(Player p, String title, String sub) {
        p.showTitle(Title.title(Text.mm(title), Text.mm(sub), Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(2600), Duration.ofMillis(700))));
    }

    /** Ouvre le journal de Doom à la page où il en est. */
    public void read(Player p) {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta m = (BookMeta) book.getItemMeta();
        m.setTitle("Journal de Doom");
        m.setAuthor("V.");
        m.addPages(pages(story(p.getUniqueId())).toArray(Component[]::new));
        book.setItemMeta(m);
        p.openBook(book);
        p.playSound(p, Sound.ITEM_BOOK_PAGE_TURN, 1f, 0.7f);
    }

    static List<Component> pages(Story s) {
        int ch = s.chapter();
        List<String> l = new ArrayList<>();
        l.add("\n\n\n<bold><#175c38>   JOURNAL\n   DE DOOM</#175c38></bold>\n\n<#5b5b5b>   Quarante morceaux.\n   Trois reliques.\n   Un trône.");
        l.add(head(1) + "Un roi est tombé d'un autre monde. En touchant le nôtre, son armure s'est brisée en quarante morceaux.\n\nLes donjons les ont avalés. " + (s.begun() ? "Celui que tu tiens est encore tiède." : "<#5b5b5b>Personne n'en a jamais ramené un."));
        if (!s.begun()) {
            l.add("\n\n\n\n<#5b5b5b><i>   Les autres pages\n   sont brûlées.\n\n   Gagne un donjon.");
            return l.stream().map(Text::mm).toList();
        }
        l.add("<#5b5b5b>Les morceaux s'appellent entre eux. Chaque coffre de donjon peut en cacher un.\n\nPlus le lieu est dur, plus il en garde.\n\n<black>Trouvés : <#175c38><bold>" + s.found + "</bold></#175c38>\n<black>Il en faut : <#175c38><bold>" + DoomPiece.total() + "</bold></#175c38>");
        l.add(head(2) + "Avant de mourir, Doom a gravé son visage dans trois lieux : sous l'améthyste, parmi les morts, au cœur du feu.\n\nTrois sceaux dans chacun, cachés contre les murs.");
        StringBuilder relics = new StringBuilder("Ils ne se montrent qu'en <#8a2b2b>Difficile</#8a2b2b> ou en <#8a2b2b>Cauchemar</#8a2b2b>.\n\nTouche les trois avant le boss, et le coffre te rendra sa relique.\n");
        for (Lair a : Lair.OPEN) {
            relics.append("\n").append(s.has(a) ? "<#175c38>✔ " : "<#8b8b8b>✘ ").append(a.shortLabel).append(s.has(a) ? "</#175c38>" : "</#8b8b8b>");
        }
        l.add(relics.toString());
        if (ch < 3) {
            l.add(burnt());
            return l.stream().map(Text::mm).toList();
        }
        l.add(head(3) + "Les reliques ont ouvert une porte. Derrière, un trône vide, et une forge encore chaude.\n\nElle ne travaille que la netherite, et les morceaux de son maître.");
        StringBuilder pieces = new StringBuilder("Pour chaque pièce : la tienne en netherite, et des fragments.\n");
        for (DoomPiece d : DoomPiece.values()) {
            pieces.append("\n").append(s.has(d) ? "<#175c38>✔ " : "<#8b8b8b>✘ ").append(d.label).append(" <#5b5b5b>· ").append(d.cost).append("</#5b5b5b>").append(s.has(d) ? "</#175c38>" : "</#8b8b8b>");
        }
        l.add(pieces + "\n\n<click:run_command:'/doom trone'><#175c38><u>Aller à la forge</u></#175c38></click>");
        if (ch < 4) {
            l.add(burnt());
            return l.stream().map(Text::mm).toList();
        }
        l.add(head(4) + "L'armure est complète, mais elle dort. Elle n'obéit qu'à un roi.\n\nPorte-la, touche le trône, et traverse la Citadelle. Au bout, il a couronné son dernier gardien.");
        if (ch < 5) {
            l.add("<#5b5b5b>Dix manches, en Cauchemar.\n\nTes amis peuvent venir : ils t'aideront, mais elle ne s'éveillera que sur celui qui la porte.\n\n<click:run_command:'/doom epreuve'><#175c38><u>Commencer l'épreuve</u></#175c38></click>");
            l.add(burnt());
            return l.stream().map(Text::mm).toList();
        }
        l.add(head(5) + "Tu as cru ramasser les restes d'un roi.\n\nC'est lui qui t'a choisi, au premier morceau.\n\n<#175c38><bold>Il n'y a jamais eu qu'un seul Doom.</bold></#175c38>\n\n<#5b5b5b>" + s.awake);
        return l.stream().map(Text::mm).toList();
    }

    private static String head(int n) {
        return "<bold><#175c38>" + "I".repeat(n > 3 ? 0 : n) + (n == 4 ? "IV" : n == 5 ? "V" : "") + ". " + Story.CHAPTERS[n - 1] + "</#175c38></bold>\n\n<black>";
    }

    private static String burnt() {
        return "\n\n\n\n<#5b5b5b><i>   La suite est brûlée.\n   Pas encore.";
    }

    // ───────────────────────────── Essais (admins) ─────────────────────────────

    /** Avance ou efface l'histoire d'un joueur : fragments, reliques, pièces, éveil, effacer. */
    public String admin(Player p, String what, int n) {
        Story s = open(p);
        switch (what) {
            case "fragments" -> {
                give(p, fragments(Math.max(1, Math.min(64, n))));
                found(p, Math.max(1, Math.min(64, n)));
            }
            case "reliques" -> {
                if (s.begun == null) {
                    s.begun = today();
                }
                s.relics.addAll(Lair.OPEN);
            }
            case "pieces" -> {
                for (DoomPiece d : DoomPiece.values()) {
                    give(p, d.make(s.awake()));
                    s.forged.add(d);
                }
                if (s.begun == null) {
                    s.begun = today();
                }
                s.relics.addAll(Lair.OPEN);
            }
            case "eveil" -> {
                if (s.begun == null) {
                    s.begun = today();
                }
                s.relics.addAll(Lair.OPEN);
                s.forged.addAll(List.of(DoomPiece.values()));
                s.awake = today();
                refresh(p);
            }
            case "effacer" -> {
                stories.remove(p.getUniqueId());
                refresh(p);
            }
            default -> {
                return "Usage : /doom admin <fragments|reliques|pieces|eveil|effacer> [nombre]";
            }
        }
        save();
        return null;
    }

    private static void give(Player p, ItemStack i) {
        for (ItemStack left : p.getInventory().addItem(i).values()) {
            p.getWorld().dropItem(p.getLocation(), left);
        }
    }

    /** L'emplacement d'armure d'une pièce (pour l'affichage). */
    public static EquipmentSlot slot(DoomPiece d) {
        return d.slot;
    }
}
