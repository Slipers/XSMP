package fr.slipers.xsmp.inventory;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.inventory.InventoryBackups.Entry;
import fr.slipers.xsmp.inventory.InventoryBackups.Kind;
import fr.slipers.xsmp.profile.ProfileManager;
import fr.slipers.xsmp.profile.ProfileState;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.DragType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * /inv : l'inventaire complet d'un joueur connecté (armure, main gauche, sac, barre, curseur, coffre de l'Ender),
 * en direct, avec des actions : prendre / poser, copier sur soi, vider, rendre.
 *
 * <p>L'écran n'est qu'un reflet : chaque clic est annulé puis rejoué à la main sur le vrai inventaire, à partir de
 * son contenu du moment. Deux personnes qui touchent au même objet ne peuvent donc ni le perdre ni le doubler.
 */
public final class InventoryManager implements Listener {

    public static final String EDIT = "xsmp.invsee.edit";
    public static final String COPY = "xsmp.invsee.copy";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM 'à' HH'h'mm").withZone(ZoneId.systemDefault());

    private final XSMPPlugin plugin;
    private final InventoryBackups backups;
    private final Map<UUID, InventoryScreen> screens = new HashMap<>();
    private BukkitTask ticker;
    private int ticks;

    public InventoryManager(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.backups = new InventoryBackups(new File(plugin.getDataFolder(), "inventaires.yml"));
    }

    public void shutdown() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        for (InventoryScreen screen : List.copyOf(screens.values())) {
            screen.viewer.closeInventory();
        }
        screens.clear();
    }

    // ───────────────────────────── Écran ─────────────────────────────

    /** Ouvre l'inventaire (ou le coffre de l'Ender) d'un joueur connecté. */
    public void open(Player viewer, Player target, Kind kind) {
        boolean self = viewer.getUniqueId().equals(target.getUniqueId());
        InventoryScreen screen = new InventoryScreen(viewer, target, kind,
                !self && viewer.hasPermission(EDIT), !self && viewer.hasPermission(COPY));
        screen.refresh(target, backups, true);
        viewer.openInventory(screen.getInventory());
        // Après openInventory : la fermeture de l'écran précédent a déjà retiré l'ancien
        if (shownTo(viewer) != screen) {
            return; // ouverture refusée par un autre plugin
        }
        screens.put(viewer.getUniqueId(), screen);
        if (ticker == null) {
            ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 2, 2);
        }
    }

    private static InventoryScreen shownTo(Player viewer) {
        return viewer.getOpenInventory().getTopInventory().getHolder(false) instanceof InventoryScreen s ? s : null;
    }

    private void tick() {
        ticks++;
        for (InventoryScreen screen : List.copyOf(screens.values())) {
            Player target = Bukkit.getPlayer(screen.target);
            if (target == null) {
                close(screen);
            } else {
                screen.refresh(target, backups, ticks % 5 == 0);
            }
        }
        if (screens.isEmpty() && ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    private void close(InventoryScreen screen) {
        screens.remove(screen.viewer.getUniqueId(), screen);
        if (shownTo(screen.viewer) == screen) {
            screen.viewer.closeInventory();
        }
        Text.send(screen.viewer, "<prefix><white>" + Text.escape(screen.targetName) + "</white> <gray>s'est déconnecté : inventaire fermé.");
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof InventoryScreen screen) {
            screens.remove(screen.viewer.getUniqueId(), screen);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        screens.remove(id);
        for (InventoryScreen screen : List.copyOf(screens.values())) {
            if (screen.target.equals(id)) {
                close(screen);
            }
        }
    }

    // ───────────────────────────── Clics ─────────────────────────────

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof InventoryScreen screen) || !(event.getWhoClicked() instanceof Player viewer)) {
            return;
        }
        // En spectateur, tous les clics arrivent déjà annulés : on les accepte quand même
        if (event.isCancelled() && viewer.getGameMode() != GameMode.SPECTATOR) {
            return;
        }
        int raw = event.getRawSlot();
        if (raw < 0) {
            return; // clic en dehors : jette ce qu'on a au curseur, comme d'habitude
        }
        if (raw >= top.getSize()) {
            if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR || event.getClick() == ClickType.DOUBLE_CLICK) {
                event.setCancelled(true); // ramasserait aussi les objets affichés en haut
            } else if (event.isShiftClick()) {
                event.setCancelled(true);
                Player target = editable(screen);
                if (target != null) {
                    moveIn(screen, viewer, target, event.getSlot());
                }
            }
            return;
        }
        event.setCancelled(true);
        ClickType click = event.getClick();
        InventoryScreen.Button button = screen.button(raw);
        if (button != null) {
            // Au tick suivant : on ne change pas d'écran au milieu d'un clic
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (screens.get(viewer.getUniqueId()) == screen) {
                    press(screen, viewer, button, click);
                }
            });
            return;
        }
        int slot = screen.slot(raw);
        if (slot < 0) {
            return;
        }
        if (click == ClickType.SWAP_OFFHAND || click == ClickType.MIDDLE || click == ClickType.CREATIVE) {
            copyOne(screen, viewer, slot, click != ClickType.SWAP_OFFHAND);
            return;
        }
        Player target = editable(screen);
        if (target != null) {
            click(screen, viewer, target, raw, click, event.getHotbarButton());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof InventoryScreen screen) || !(event.getWhoClicked() instanceof Player viewer)) {
            return;
        }
        Set<Integer> raws = event.getRawSlots();
        if (raws.stream().noneMatch(r -> r < top.getSize())) {
            return;
        }
        event.setCancelled(true);
        if (raws.stream().anyMatch(r -> r >= top.getSize() || screen.slot(r) < 0)) {
            return;
        }
        boolean single = event.getType() == DragType.SINGLE;
        List<Integer> dragged = new ArrayList<>(raws);
        // Au tick suivant : pendant l'événement, le serveur remet lui-même l'ancien curseur
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player target = screens.get(viewer.getUniqueId()) == screen ? editable(screen) : null;
            if (target != null) {
                drag(screen, viewer, target, dragged, single);
            }
        });
    }

    /** Le joueur regardé, si on a le droit et la possibilité d'y toucher maintenant. */
    private Player editable(InventoryScreen screen) {
        Player target = Bukkit.getPlayer(screen.target);
        if (!screen.edit || target == null) {
            return null;
        }
        String error = untouchable(target);
        if (error != null) {
            screen.viewer.sendActionBar(Text.mm("<red>" + error));
            return null;
        }
        return target;
    }

    /** Pourquoi on ne peut pas modifier l'inventaire de ce joueur tout de suite (null = on peut). */
    private String untouchable(Player target) {
        if (target.isDead()) {
            return Text.escape(target.getName()) + " est mort : attends sa réapparition.";
        }
        if (plugin.applications().isWaiting(target)) {
            return Text.escape(target.getName()) + " est dans la salle d'attente : son vrai inventaire est rangé.";
        }
        return null;
    }

    private void click(InventoryScreen screen, Player viewer, Player target, int raw, ClickType click, int hotbar) {
        int slot = screen.slot(raw);
        Inventory inv = screen.source(target);
        ItemStack current = clean(inv.getItem(slot));
        if (!screen.shows(raw, current)) {
            screen.refresh(target, backups, false); // ça vient de changer : on ne prend pas autre chose que ce qui est affiché
            return;
        }
        ItemStack cursor = clean(viewer.getItemOnCursor());
        switch (click) {
            case LEFT, RIGHT -> {
                if (cursor == null) {
                    if (current == null) {
                        return;
                    }
                    int taken = click == ClickType.LEFT ? current.getAmount() : (current.getAmount() + 1) / 2;
                    inv.setItem(slot, amount(current, current.getAmount() - taken));
                    viewer.setItemOnCursor(amount(current, taken));
                } else if (current == null || current.isSimilar(cursor)) {
                    place(screen, viewer, inv, slot, click == ClickType.LEFT ? cursor.getAmount() : 1);
                } else if (screen.accepts(slot, cursor) && cursor.getAmount() <= screen.limit(slot, cursor)) {
                    inv.setItem(slot, cursor);
                    viewer.setItemOnCursor(current);
                }
            }
            case SHIFT_LEFT, SHIFT_RIGHT -> {
                if (current != null) {
                    inv.setItem(slot, leftover(viewer.getInventory().addItem(current.clone())));
                }
            }
            case NUMBER_KEY -> {
                if (hotbar < 0) {
                    return;
                }
                ItemStack mine = clean(viewer.getInventory().getItem(hotbar));
                if (mine == null || screen.accepts(slot, mine) && mine.getAmount() <= screen.limit(slot, mine)) {
                    inv.setItem(slot, mine);
                    viewer.getInventory().setItem(hotbar, current);
                }
            }
            default -> {
                return;
            }
        }
        screen.refresh(target, backups, false);
    }

    /** Glisser un objet sur plusieurs cases : partagé (gauche) ou un par case (droit). */
    private void drag(InventoryScreen screen, Player viewer, Player target, List<Integer> raws, boolean single) {
        if (raws.size() == 1) {
            click(screen, viewer, target, raws.getFirst(), single ? ClickType.RIGHT : ClickType.LEFT, -1);
            return;
        }
        ItemStack cursor = clean(viewer.getItemOnCursor());
        if (cursor == null) {
            return;
        }
        int each = single ? 1 : Math.max(1, cursor.getAmount() / raws.size());
        for (int raw : raws) {
            place(screen, viewer, screen.source(target), screen.slot(raw), each);
        }
        screen.refresh(target, backups, false);
    }

    /** Pose jusqu'à {@code wanted} objets du curseur dans la case (vide ou du même objet). */
    private void place(InventoryScreen screen, Player viewer, Inventory inv, int slot, int wanted) {
        ItemStack cursor = clean(viewer.getItemOnCursor());
        ItemStack current = clean(inv.getItem(slot));
        if (cursor == null || current != null && !current.isSimilar(cursor) || !screen.accepts(slot, cursor)) {
            return;
        }
        int already = current == null ? 0 : current.getAmount();
        int placed = Math.min(Math.min(wanted, cursor.getAmount()), screen.limit(slot, cursor) - already);
        if (placed > 0) {
            inv.setItem(slot, amount(cursor, already + placed));
            viewer.setItemOnCursor(amount(cursor, cursor.getAmount() - placed));
        }
    }

    /** Maj + clic dans son propre inventaire : envoie l'objet chez le joueur regardé. */
    private void moveIn(InventoryScreen screen, Player viewer, Player target, int slot) {
        ItemStack mine = clean(viewer.getInventory().getItem(slot));
        if (mine != null) {
            viewer.getInventory().setItem(slot, leftover(screen.source(target).addItem(mine)));
            screen.refresh(target, backups, false);
        }
    }

    /** Copie d'un seul objet : dans le sac (touche F) ou au curseur (clic molette en créatif). */
    private void copyOne(InventoryScreen screen, Player viewer, int slot, boolean toCursor) {
        Player target = Bukkit.getPlayer(screen.target);
        ItemStack item = target == null ? null : clean(screen.source(target).getItem(slot));
        if (!screen.copy || item == null) {
            return;
        }
        if (toCursor) {
            if (viewer.getGameMode() == GameMode.CREATIVE && clean(viewer.getItemOnCursor()) == null) {
                viewer.setItemOnCursor(amount(item, item.getMaxStackSize()));
            }
            return;
        }
        viewer.sendActionBar(addAll(viewer.getInventory(), item)
                ? Text.mm("<green>✔ Copie reçue <gray>(l'original reste chez " + Text.escape(target.getName()) + ")")
                : Text.mm("<red>Plus de place dans ton inventaire."));
    }

    // ───────────────────────────── Boutons ─────────────────────────────

    private void press(InventoryScreen screen, Player viewer, InventoryScreen.Button button, ClickType click) {
        Player target = Bukkit.getPlayer(screen.target);
        if (target == null) {
            return;
        }
        boolean confirmed = screen.confirm(button);
        switch (button) {
            case COPY -> tell(viewer, click.isRightClick() ? copyAdd(viewer, target, screen.kind) : copyReplace(viewer, target, screen.kind));
            case MINE -> tell(viewer, restore(viewer, viewer, screen.kind));
            case SWITCH -> open(viewer, target, screen.kind == Kind.ENDER ? Kind.INVENTORY : Kind.ENDER);
            case TELEPORT -> {
                viewer.closeInventory();
                viewer.teleport(target);
            }
            case GIVE_BACK -> {
                if (confirmed) {
                    tell(viewer, restore(viewer, target, screen.kind));
                }
            }
            case CLEAR -> {
                if (confirmed) {
                    tell(viewer, clear(viewer, target, screen.kind));
                }
            }
        }
        if (screens.get(viewer.getUniqueId()) == screen) {
            screen.refresh(target, backups, true);
        }
    }

    private static void tell(Player viewer, String message) {
        Text.send(viewer, "<prefix>" + message);
    }

    // ───────────────────────────── Actions ─────────────────────────────
    // Chaque action renvoie le message à afficher (MiniMessage, sans préfixe).

    /** Mon inventaire devient une copie du sien, case par case. Le mien est mis de côté avant. */
    public String copyReplace(Player viewer, Player target, Kind kind) {
        String refusal = copyRefusal(viewer, target, kind);
        if (refusal != null) {
            return refusal;
        }
        if (!backup(viewer, kind, "avant la copie de " + target.getName())) {
            return "<red>Copie annulée : impossible de mettre ton " + kind.label() + " de côté (voir la console).";
        }
        source(viewer, kind).setContents(copy(source(target, kind).getContents()));
        plugin.getLogger().info("[Inventaires] " + viewer.getName() + " a copié " + kind.withArticle() + " de " + target.getName() + ".");
        return "<green>✔ Tu as une copie de " + kind.withArticle() + " de <white>" + Text.escape(target.getName()) + "</white>.</green> <gray>Le tien est de côté : "
                + "<click:run_command:'/invsee rendre" + (kind == Kind.ENDER ? " ender" : "") + "'><hover:show_text:'<gray>Le remet comme avant la copie'>"
                + "<yellow>[Reprendre le mien]</yellow></hover></click>";
    }

    /** Ajoute une copie de ses objets aux miens, seulement si tout rentre. */
    public String copyAdd(Player viewer, Player target, Kind kind) {
        String refusal = copyRefusal(viewer, target, kind);
        if (refusal != null) {
            return refusal;
        }
        if (!addAll(source(viewer, kind), source(target, kind).getContents())) {
            return "<red>Pas assez de place dans ton " + kind.label() + " pour tout ajouter.</red> <gray>Clic gauche : remplace le tien (gardé de côté).";
        }
        plugin.getLogger().info("[Inventaires] " + viewer.getName() + " a ajouté à ses objets une copie de " + kind.withArticle() + " de " + target.getName() + ".");
        return "<green>✔ Copie des objets de <white>" + Text.escape(target.getName()) + "</white> ajoutée aux tiens.";
    }

    private String copyRefusal(Player viewer, Player target, Kind kind) {
        if (!viewer.hasPermission(COPY)) {
            return "<red>Tu n'as pas la permission de copier un inventaire.";
        }
        if (viewer.getUniqueId().equals(target.getUniqueId())) {
            return "<red>C'est déjà ton inventaire.";
        }
        String error = untouchable(viewer);
        if (error != null) {
            return "<red>" + error;
        }
        return isEmpty(source(target, kind)) ? "<gray>Rien à copier : " + kind.withArticle() + " de <white>" + Text.escape(target.getName()) + "</white> est vide." : null;
    }

    /** Vide l'inventaire d'un joueur ; il est gardé de côté pour pouvoir le rendre. */
    public String clear(Player actor, Player target, Kind kind) {
        if (!actor.hasPermission(EDIT)) {
            return "<red>Tu n'as pas la permission de modifier un inventaire.";
        }
        String error = untouchable(target);
        if (error != null) {
            return "<red>" + error;
        }
        Inventory inv = source(target, kind);
        String subject = capital(kind.withArticle()) + " de <white>" + Text.escape(target.getName()) + "</white>";
        if (isEmpty(inv)) {
            return "<gray>" + subject + " est déjà vide.";
        }
        if (!backup(target, kind, "vidé par " + actor.getName())) {
            return "<red>Rien n'a été vidé : impossible de mettre les objets de côté (voir la console).";
        }
        inv.clear();
        plugin.getLogger().info("[Inventaires] " + actor.getName() + " a vidé " + kind.withArticle() + " de " + target.getName() + ".");
        return "<green>✔ " + subject + " est vidé.</green> <click:run_command:'/invsee " + target.getName() + " rendre" + (kind == Kind.ENDER ? " ender" : "")
                + "'><hover:show_text:'<gray>Remet tout comme avant'><yellow>[Annuler]</yellow></hover></click>";
    }

    /** Remet à un joueur le dernier inventaire mis de côté (à la place de ce qu'il a). */
    public String restore(Player actor, Player target, Kind kind) {
        boolean self = actor.getUniqueId().equals(target.getUniqueId());
        if (!self && !actor.hasPermission(EDIT)) {
            return "<red>Tu n'as pas la permission de modifier un inventaire.";
        }
        String subject = self ? "ton " + kind.label() : kind.withArticle() + " de <white>" + Text.escape(target.getName()) + "</white>";
        Entry entry = backups.last(target.getUniqueId(), kind);
        if (entry == null) {
            return "<gray>Rien de côté pour " + subject + ".";
        }
        String error = untouchable(target);
        if (error != null) {
            return "<red>" + error;
        }
        ProfileManager.Profile active = plugin.profiles().active(target);
        if (active != null && !entry.profile().isEmpty() && !entry.profile().equals(active.id())) {
            return "<red>Ce qui est de côté vient d'un autre profil : il faut d'abord y revenir avec <white>/profile</white>.";
        }
        Inventory inv = source(target, kind);
        try {
            inv.setContents(ProfileState.decode(entry.items(), inv.getSize()));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "[Inventaires] Sauvegarde illisible pour " + target.getName(), e);
            return "<red>Cette sauvegarde est illisible (voir la console).";
        }
        try {
            backups.dropLast(target.getUniqueId(), kind);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "[Inventaires] Écriture de inventaires.yml impossible", e);
        }
        plugin.getLogger().info("[Inventaires] " + actor.getName() + " a remis " + kind.withArticle() + " de " + target.getName() + " (" + entry.reason() + ").");
        int left = backups.size(target.getUniqueId(), kind);
        return "<green>✔ " + capital(subject) + " est revenu comme " + describe(entry) + ".</green>" + (left > 0 ? " <gray>Encore " + left + " de côté." : "");
    }

    /** « avant la copie de Bob, le 12/12 à 20h15 ». */
    static String describe(Entry entry) {
        String reason = entry.reason().startsWith("vidé") ? "avant d'être " + entry.reason() : entry.reason();
        return Text.escape(reason) + ", le " + DATE.format(Instant.ofEpochMilli(entry.date()));
    }

    private boolean backup(Player p, Kind kind, String reason) {
        ProfileManager.Profile active = plugin.profiles().active(p);
        try {
            backups.push(p.getUniqueId(), kind, new Entry(System.currentTimeMillis(), reason, active == null ? "" : active.id(),
                    ProfileState.encode(source(p, kind).getContents())));
            return true;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "[Inventaires] Impossible de mettre de côté " + kind.withArticle() + " de " + p.getName(), e);
            return false;
        }
    }

    // ───────────────────────────── Objets ─────────────────────────────

    static Inventory source(Player p, Kind kind) {
        return kind == Kind.ENDER ? p.getEnderChest() : p.getInventory();
    }

    /** Copie indépendante de l'objet, ou null si la case est vide. */
    static ItemStack clean(ItemStack item) {
        return item == null || item.isEmpty() ? null : item.clone();
    }

    private static ItemStack amount(ItemStack item, int amount) {
        return amount <= 0 ? null : item.asQuantity(amount);
    }

    private static ItemStack leftover(Map<Integer, ItemStack> rest) {
        return rest.isEmpty() ? null : rest.values().iterator().next();
    }

    private static ItemStack[] copy(ItemStack[] items) {
        ItemStack[] out = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            out[i] = clean(items[i]);
        }
        return out;
    }

    private static boolean isEmpty(Inventory inv) {
        for (ItemStack item : inv.getContents()) {
            if (item != null && !item.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** Ajoute une copie de tous les objets, ou d'aucun s'il manque de la place. */
    private static boolean addAll(Inventory inv, ItemStack... items) {
        ItemStack[] before = copy(inv.getContents());
        List<ItemStack> toAdd = new ArrayList<>();
        for (ItemStack item : items) {
            ItemStack c = clean(item);
            if (c != null) {
                toAdd.add(c);
            }
        }
        if (inv.addItem(toAdd.toArray(ItemStack[]::new)).isEmpty()) {
            return true;
        }
        inv.setContents(before);
        return false;
    }

    private static String capital(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
