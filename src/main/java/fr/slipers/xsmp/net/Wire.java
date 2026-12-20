package fr.slipers.xsmp.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Messages entre XSMP sur le proxy et XSMP sur le lobby et le SMP, par le canal {@value #CHANNEL} : un type et un
 * objet JSON. Java pur et Gson seulement (chargé aussi par Velocity, sans Bukkit).
 * <p>
 * Le jeu limite un message du proxy vers un serveur à 32 Ko : un long message est coupé en morceaux, recollés à
 * l'arrivée ({@link Assembler}).
 */
public final class Wire {

    public static final String CHANNEL = "xsmp:net";
    /** Change si le format des messages change : un XSMP plus ancien ignore alors les messages qu'il ne comprend pas. */
    public static final int PROTOCOL = 1;
    private static final int PART = 30_000;

    private Wire() {
    }

    public record Message(String type, JsonObject body) {
    }

    /**
     * Ouvert d'après le dernier état envoyé par ce serveur, en tenant compte des horaires annoncés : il a pu ouvrir ou
     * fermer depuis sans pouvoir le dire (personne dessus pour porter le message). Inconnu : ouvert.
     */
    public static boolean serverOpen(JsonObject status) {
        if (status == null || !status.has("open")) {
            return true;
        }
        long now = System.currentTimeMillis();
        if (status.get("open").getAsBoolean()) {
            long closesAt = status.has("closesAt") ? status.get("closesAt").getAsLong() : -1;
            return closesAt <= 0 || now < closesAt;
        }
        long opensAt = status.has("opensAt") ? status.get("opensAt").getAsLong() : -1;
        return opensAt > 0 && now >= opensAt;
    }

    /** Le message, en un ou plusieurs morceaux à envoyer dans l'ordre. */
    public static List<byte[]> encode(String type, JsonObject body) {
        byte[] json = (body == null ? new JsonObject() : body).toString().getBytes(StandardCharsets.UTF_8);
        byte[] name = type.getBytes(StandardCharsets.UTF_8);
        byte[] whole = new byte[4 + name.length + json.length];
        whole[0] = (byte) (name.length >>> 24);
        whole[1] = (byte) (name.length >>> 16);
        whole[2] = (byte) (name.length >>> 8);
        whole[3] = (byte) name.length;
        System.arraycopy(name, 0, whole, 4, name.length);
        System.arraycopy(json, 0, whole, 4 + name.length, json.length);
        int count = Math.max(1, (whole.length + PART - 1) / PART);
        long id = ThreadLocalRandom.current().nextLong();
        List<byte[]> parts = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int from = i * PART;
            int len = Math.min(PART, whole.length - from);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(len + 24);
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeInt(PROTOCOL);
                out.writeLong(id);
                out.writeShort(i);
                out.writeShort(count);
                out.writeInt(len);
                out.write(whole, from, len);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            parts.add(bytes.toByteArray());
        }
        return parts;
    }

    /** Recolle les morceaux reçus d'une même source ; un message incomplet depuis plus d'une minute est oublié. */
    public static final class Assembler {
        private record Pending(byte[][] parts, long since) {
        }

        private final Map<Long, Pending> pending = new HashMap<>();

        /** Le message complet, ou null (morceau en attente, message illisible ou d'un autre protocole). */
        public synchronized Message accept(byte[] data) {
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
                if (in.readInt() != PROTOCOL) {
                    return null;
                }
                long id = in.readLong();
                int index = in.readShort();
                int count = in.readShort();
                int len = in.readInt();
                if (count < 1 || count > 2000 || index < 0 || index >= count || len < 0 || len > PART) {
                    return null;
                }
                byte[] part = in.readNBytes(len);
                byte[] whole;
                if (count == 1) {
                    whole = part;
                } else {
                    long now = System.currentTimeMillis();
                    pending.values().removeIf(p -> now - p.since > 60_000);
                    Pending p = pending.computeIfAbsent(id, k -> new Pending(new byte[count][], now));
                    if (p.parts.length != count) {
                        pending.remove(id);
                        return null;
                    }
                    p.parts[index] = part;
                    for (byte[] b : p.parts) {
                        if (b == null) {
                            return null;
                        }
                    }
                    pending.remove(id);
                    ByteArrayOutputStream all = new ByteArrayOutputStream();
                    for (byte[] b : p.parts) {
                        all.write(b);
                    }
                    whole = all.toByteArray();
                }
                int nameLen = ((whole[0] & 0xff) << 24) | ((whole[1] & 0xff) << 16) | ((whole[2] & 0xff) << 8) | (whole[3] & 0xff);
                if (nameLen < 1 || nameLen > 200 || 4 + nameLen > whole.length) {
                    return null;
                }
                String type = new String(whole, 4, nameLen, StandardCharsets.UTF_8);
                String json = new String(whole, 4 + nameLen, whole.length - 4 - nameLen, StandardCharsets.UTF_8);
                return new Message(type, JsonParser.parseString(json).getAsJsonObject());
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
    }
}
