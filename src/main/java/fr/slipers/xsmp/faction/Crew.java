package fr.slipers.xsmp.faction;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** L'avancée d'une faction (ou d'un joueur solo) : son expérience, ses quêtes de la semaine, son coffre. */
public final class Crew {

    public static final int MAX_LEVEL = 20;
    /** Niveaux où le coffre gagne une rangée. */
    private static final int[] ROWS = {1, 3, 5, 8, 11, 15};

    final String owner;
    int xp;
    /** Quêtes réussies en tout. */
    int finished;
    long week;
    /** Joueurs actifs au début de la semaine : la taille des quêtes en dépend. */
    int size = 1;
    final Map<String, Integer> done = new HashMap<>();
    /** Ce que chacun a apporté, par quête. */
    final Map<String, Map<UUID, Integer>> parts = new HashMap<>();
    ItemStack[] chest = new ItemStack[0];

    Crew(String owner) {
        this.owner = owner;
    }

    public String owner() {
        return owner;
    }

    public int xp() {
        return xp;
    }

    public int finished() {
        return finished;
    }

    // ───────────────────────────── Niveaux ─────────────────────────────

    /** Expérience pour passer du niveau {@code level} au suivant. */
    public static int step(int level) {
        return 150 + 75 * (level - 1);
    }

    /** Expérience totale à l'arrivée au niveau {@code level}. */
    static int start(int level) {
        int sum = 0;
        for (int l = 1; l < level; l++) {
            sum += step(l);
        }
        return sum;
    }

    public int level() {
        int l = 1;
        while (l < MAX_LEVEL && xp >= start(l + 1)) {
            l++;
        }
        return l;
    }

    /** L'expérience gagnée depuis le début de ce niveau. */
    public int into() {
        return xp - start(level());
    }

    public static int rows(int level) {
        int n = 0;
        for (int at : ROWS) {
            if (level >= at) {
                n++;
            }
        }
        return n;
    }

    /** Les XCoins donnés à chaque membre à ce niveau (0 : aucun). */
    public static int coins(int level) {
        return switch (level) {
            case 5 -> 100;
            case 10 -> 200;
            case 15 -> 300;
            case 20 -> 500;
            default -> 0;
        };
    }

    // ───────────────────────────── Quêtes ─────────────────────────────

    public int target(Quest q) {
        return q.target(size);
    }

    public int done(Quest q) {
        return Math.min(target(q), done.getOrDefault(q.id(), 0));
    }

    public boolean complete(Quest q) {
        return done(q) >= target(q);
    }

    public int part(Quest q, UUID who) {
        return parts.getOrDefault(q.id(), Map.of()).getOrDefault(who, 0);
    }

    /** Sa part dans les quêtes de la semaine, de 0 à 1 (1 : il aurait tout fait seul). */
    public double share(UUID who, Iterable<Quest> quests) {
        double sum = 0;
        int n = 0;
        for (Quest q : quests) {
            sum += Math.min(1, part(q, who) / (double) target(q));
            n++;
        }
        return n == 0 ? 0 : sum / n;
    }

    // ───────────────────────────── Fichier ─────────────────────────────

    boolean empty() {
        return xp == 0 && done.isEmpty() && !hasItems();
    }

    boolean hasItems() {
        for (ItemStack i : chest) {
            if (i != null && !i.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    void save(ConfigurationSection s) {
        s.set("xp", xp);
        s.set("faites", finished);
        s.set("semaine", week);
        s.set("joueurs", size);
        done.forEach((q, n) -> s.set("quetes." + q, n));
        parts.forEach((q, m) -> m.forEach((u, n) -> s.set("parts." + q + "." + u, n)));
        if (hasItems()) {
            s.set("coffre", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(chest)));
        }
    }

    static Crew load(String owner, ConfigurationSection s) {
        Crew c = new Crew(owner);
        c.xp = s.getInt("xp");
        c.finished = s.getInt("faites");
        c.week = s.getLong("semaine");
        c.size = Math.max(1, s.getInt("joueurs", 1));
        ConfigurationSection q = s.getConfigurationSection("quetes");
        if (q != null) {
            q.getKeys(false).forEach(k -> c.done.put(k, q.getInt(k)));
        }
        ConfigurationSection p = s.getConfigurationSection("parts");
        if (p != null) {
            for (String k : p.getKeys(false)) {
                ConfigurationSection m = p.getConfigurationSection(k);
                if (m != null) {
                    Map<UUID, Integer> map = new HashMap<>();
                    m.getKeys(false).forEach(u -> map.put(UUID.fromString(u), m.getInt(u)));
                    c.parts.put(k, map);
                }
            }
        }
        String items = s.getString("coffre");
        if (items != null) {
            c.chest = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(items));
        }
        return c;
    }
}
