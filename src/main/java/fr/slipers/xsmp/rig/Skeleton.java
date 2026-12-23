package fr.slipers.xsmp.rig;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Le squelette d'un modèle fait sous Blockbench : ses os, dans l'ordre (un os vient toujours après son parent), et le
 * modèle du pack que porte chacun. Les fichiers {@code rigs/<nom>.json} sont écrits par {@code modeles/pipeline/export.js}.
 * <p>
 * Repère : 16 unités = 1 bloc, +Y en haut, -Z devant, +X à droite du personnage.
 */
public final class Skeleton {

    /**
     * Un os. {@code pos} : son pivot dans le repère du parent ; {@code rest} : sa rotation de départ ; {@code scale} : de
     * combien agrandir son modèle (les grands os sont réduits dans le pack) ; {@code model} : objet du pack, null si vide ;
     * {@code skull} : c'est la tête d'un joueur (l'objet du jeu), posée sur son pivot ; {@code slot} : un objet s'y accroche (chapeau).
     */
    public record Bone(int index, String name, int parent, Vector3f pos, Quaternionf rest, float scale, String model, boolean skull, boolean slot) {
    }

    private static final Map<String, Skeleton> CACHE = new ConcurrentHashMap<>();

    private final String name;
    private final List<Bone> bones;
    private final Map<String, Integer> index = new HashMap<>();

    private Skeleton(String name, List<Bone> bones) {
        this.name = name;
        this.bones = List.copyOf(bones);
        for (Bone b : bones) {
            index.put(b.name(), b.index());
        }
    }

    public static Skeleton of(String name) {
        return CACHE.computeIfAbsent(name, Skeleton::load);
    }

    private static Skeleton load(String name) {
        try (InputStream in = Skeleton.class.getResourceAsStream("/rigs/" + name + ".json")) {
            if (in == null) {
                throw new IllegalArgumentException("Modèle inconnu : " + name);
            }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            String path = root.get("path").getAsString();
            List<Bone> bones = new ArrayList<>();
            Map<String, Integer> seen = new HashMap<>();
            for (JsonElement e : root.getAsJsonArray("bones")) {
                JsonObject o = e.getAsJsonObject();
                String bone = o.get("name").getAsString();
                int parent = o.get("parent").isJsonNull() ? -1 : seen.get(o.get("parent").getAsString());
                Vector3f r = vec(o.getAsJsonArray("rot"));
                Bone b = new Bone(bones.size(), bone, parent, vec(o.getAsJsonArray("pos")), euler(r.x, r.y, r.z), o.get("scale").getAsFloat(),
                        o.get("model").getAsBoolean() ? path + "/" + bone : null, o.has("skull"), o.has("slot"));
                seen.put(bone, b.index());
                bones.add(b);
            }
            return new Skeleton(name, bones);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Vector3f vec(JsonArray a) {
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    /** Rotation en degrés, dans l'ordre de Blockbench (X, puis Y, puis Z). */
    static Quaternionf euler(double x, double y, double z) {
        return new Quaternionf().rotationZYX((float) Math.toRadians(z), (float) Math.toRadians(y), (float) Math.toRadians(x));
    }

    public String name() {
        return name;
    }

    public List<Bone> bones() {
        return bones;
    }

    public boolean has(String bone) {
        return index.containsKey(bone);
    }

    int index(String bone) {
        Integer i = index.get(bone);
        if (i == null) {
            throw new IllegalArgumentException(name + " n'a pas d'os " + bone);
        }
        return i;
    }
}
