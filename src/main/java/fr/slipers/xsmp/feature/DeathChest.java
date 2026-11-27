package fr.slipers.xsmp.feature;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * Un coffre de mort : le stuff d'un joueur mort, rangé dans un coffre là où il est mort.
 * <p>
 * Tant que personne n'est dans la zone, rien ne bouge. Dès qu'un joueur y est, un délai (5 min par défaut)
 * s'écoule pour retrouver le coffre ; ensuite, il perd un objet au hasard à chaque intervalle (1 min par défaut)
 * tant que quelqu'un est encore dans la zone. Ouvert par son propriétaire : il est retrouvé, plus rien ne se perd.
 */
public final class DeathChest {

    /** Position du bloc du coffre. */
    public record Pos(UUID world, int x, int y, int z) {
        public static Pos of(Block block) {
            return new Pos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }

        public int chunkX() {
            return x >> 4;
        }

        public int chunkZ() {
            return z >> 4;
        }
    }

    /** Un objet du coffre, avec l'emplacement qu'il avait dans l'inventaire (-1 si inconnu). */
    public static final class Entry {
        ItemStack item;
        final int slot;

        Entry(ItemStack item, int slot) {
            this.item = item;
            this.slot = slot;
        }

        public ItemStack item() {
            return item;
        }
    }

    /** Ce qui s'est passé pendant une seconde. */
    public enum Tick { NONE, STARTED, RESUMED, PAUSED, LOSS }

    /** Inventaire affiché quand on ouvre le coffre (les objets qui n'ont pas pu être rendus). */
    public static final class View implements InventoryHolder {
        final DeathChest chest;
        Inventory inventory;
        /** Objets au-delà des 54 cases, gardés de côté. */
        final List<Entry> hidden = new ArrayList<>();

        View(DeathChest chest) {
            this.chest = chest;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    static final int MAX_LOST_NAMES = 4;

    final UUID owner;
    final String ownerName;
    final Pos pos;
    final BlockFace facing;
    final long created;
    final List<Entry> items = new ArrayList<>();
    int xp;

    int graceLeft;
    int lossLeft;
    boolean started;
    boolean found;
    int lost;
    /** Noms (MiniMessage) des derniers objets perdus, le plus récent en premier. */
    final List<String> lostNames = new ArrayList<>();

    /** Quelqu'un était dans la zone à la dernière seconde. */
    transient boolean running;
    transient TextDisplay display;
    transient String shownText;
    transient View view;

    DeathChest(UUID owner, String ownerName, Pos pos, BlockFace facing, long created, int graceSeconds) {
        this.owner = owner;
        this.ownerName = ownerName;
        this.pos = pos;
        this.facing = facing;
        this.created = created;
        this.graceLeft = graceSeconds;
    }

    public UUID owner() {
        return owner;
    }

    public String ownerName() {
        return ownerName;
    }

    public Pos pos() {
        return pos;
    }

    public long created() {
        return created;
    }

    public int itemCount() {
        return items.size() + (view == null ? 0 : view.hidden.size());
    }

    public int xp() {
        return xp;
    }

    public int lost() {
        return lost;
    }

    public List<String> lostNames() {
        return List.copyOf(lostNames);
    }

    public boolean found() {
        return found;
    }

    public boolean started() {
        return started;
    }

    public boolean running() {
        return running;
    }

    public int graceLeft() {
        return graceLeft;
    }

    public int lossLeft() {
        return lossLeft;
    }

    /** Secondes avant le prochain événement (fin du délai, ou prochaine perte). */
    public int secondsLeft() {
        return graceLeft > 0 ? graceLeft : lossLeft;
    }

    public Location location(World world) {
        return new Location(world, pos.x, pos.y, pos.z);
    }

    /**
     * Avance d'une seconde. {@code occupied} : quelqu'un (selon le réglage) est dans la zone.
     * Le délai et les pertes sont en pause tant que la zone est vide ; ils reprennent où ils en étaient.
     */
    Tick tick(boolean occupied, int lossInterval) {
        if (found) {
            running = false;
            return Tick.NONE;
        }
        boolean was = running;
        running = occupied;
        if (!occupied) {
            return was ? Tick.PAUSED : Tick.NONE;
        }
        Tick result = was ? Tick.NONE : started ? Tick.RESUMED : Tick.STARTED;
        started = true;
        if (graceLeft > 0) {
            graceLeft--;
            if (graceLeft == 0) {
                // fin du délai : premier objet perdu, puis un par intervalle
                lossLeft = lossInterval;
                return Tick.LOSS;
            }
            return result;
        }
        if (lossLeft <= 0) {
            lossLeft = lossInterval;
        }
        lossLeft--;
        if (lossLeft <= 0) {
            lossLeft = lossInterval;
            return Tick.LOSS;
        }
        return result;
    }

    /** Retient un objet perdu (nom MiniMessage). */
    void recordLoss(String name) {
        lost++;
        lostNames.addFirst(name);
        while (lostNames.size() > MAX_LOST_NAMES) {
            lostNames.removeLast();
        }
    }

    /**
     * Pour chaque objet lâché à la mort, l'emplacement d'inventaire qu'il occupait (-1 si introuvable).
     * Chaque emplacement ne sert qu'une fois.
     */
    static <T> int[] matchSlots(List<T> drops, T[] contents, BiPredicate<T, T> same) {
        int[] slots = new int[drops.size()];
        boolean[] used = new boolean[contents.length];
        for (int d = 0; d < drops.size(); d++) {
            slots[d] = -1;
            T drop = drops.get(d);
            for (int i = 0; i < contents.length; i++) {
                if (!used[i] && contents[i] != null && same.test(contents[i], drop)) {
                    used[i] = true;
                    slots[d] = i;
                    break;
                }
            }
        }
        return slots;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof DeathChest other && other.pos.equals(pos);
    }

    @Override
    public int hashCode() {
        return Objects.hash(pos);
    }
}
