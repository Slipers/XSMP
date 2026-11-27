package fr.slipers.xsmp.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Whitelist propre au plugin (indépendante de la whitelist vanilla).
 * Un joueur ajouté par pseudo sans UUID connu est reconnu par son pseudo, puis son UUID est
 * enregistré à sa première connexion.
 */
public final class Whitelist {

    public static final class Entry {
        private String name;
        private UUID uuid;
        private final long addedAt;
        private final String addedBy;

        Entry(String name, UUID uuid, long addedAt, String addedBy) {
            this.name = name;
            this.uuid = uuid;
            this.addedAt = addedAt;
            this.addedBy = addedBy;
        }

        public String name() {
            return name;
        }

        public UUID uuid() {
            return uuid;
        }

        public long addedAt() {
            return addedAt;
        }

        public String addedBy() {
            return addedBy;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    public synchronized List<Entry> entries() {
        List<Entry> copy = new ArrayList<>(entries);
        copy.sort(Comparator.comparing(e -> e.name.toLowerCase()));
        return copy;
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized boolean contains(UUID uuid, String name) {
        for (Entry e : entries) {
            if (e.uuid != null ? e.uuid.equals(uuid) : e.name.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    public synchronized boolean containsName(String name) {
        return find(name) != null;
    }

    private Entry find(String name) {
        for (Entry e : entries) {
            if (e.name.equalsIgnoreCase(name)) {
                return e;
            }
        }
        return null;
    }

    private Entry find(UUID uuid) {
        if (uuid == null) {
            return null;
        }
        for (Entry e : entries) {
            if (uuid.equals(e.uuid)) {
                return e;
            }
        }
        return null;
    }

    /** @return false si le joueur est déjà dans la whitelist */
    public synchronized boolean add(String name, UUID uuid, String addedBy) {
        if (find(name) != null || find(uuid) != null) {
            return false;
        }
        entries.add(new Entry(name, uuid, System.currentTimeMillis(), addedBy));
        return true;
    }

    public synchronized boolean remove(String name) {
        return entries.removeIf(e -> e.name.equalsIgnoreCase(name));
    }

    /** Met à jour pseudo/UUID à la connexion. @return true si quelque chose a changé */
    public synchronized boolean updateIdentity(UUID uuid, String name) {
        Entry byUuid = find(uuid);
        if (byUuid != null) {
            if (!byUuid.name.equals(name)) {
                byUuid.name = name;
                return true;
            }
            return false;
        }
        Entry byName = find(name);
        if (byName != null && byName.uuid == null) {
            byName.uuid = uuid;
            byName.name = name;
            return true;
        }
        return false;
    }

    synchronized void load(List<Map<?, ?>> raw) {
        entries.clear();
        for (Map<?, ?> map : raw) {
            Object name = map.get("name");
            if (name == null) {
                continue;
            }
            UUID uuid = null;
            Object rawUuid = map.get("uuid");
            if (rawUuid != null && !rawUuid.toString().isBlank()) {
                try {
                    uuid = UUID.fromString(rawUuid.toString());
                } catch (IllegalArgumentException ignored) {
                    // UUID illisible : on garde le pseudo
                }
            }
            long addedAt = map.get("added-at") instanceof Number n ? n.longValue() : System.currentTimeMillis();
            Object by = map.get("added-by");
            entries.add(new Entry(name.toString(), uuid, addedAt, by == null ? "?" : by.toString()));
        }
    }

    synchronized List<Map<String, Object>> serialize() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Entry e : entries) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", e.name);
            map.put("uuid", e.uuid == null ? "" : e.uuid.toString());
            map.put("added-at", e.addedAt);
            map.put("added-by", e.addedBy);
            out.add(map);
        }
        return out;
    }
}
