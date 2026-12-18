package fr.slipers.xsmp.util;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Lecture / écriture minimale du format NBT de Minecraft (fichiers joueurs compressés), sans passer par le serveur.
 * Un compound devient une {@code Map<String, Object>} (ordre gardé), une liste un {@link ListTag}, les nombres
 * leurs types Java ({@code Byte}, {@code Short}, {@code Integer}, {@code Long}, {@code Float}, {@code Double}),
 * les tableaux {@code byte[]}, {@code int[]}, {@code long[]}.
 */
public final class Nbt {

    private static final int MAX_DEPTH = 512;

    private Nbt() {
    }

    /** Une liste NBT garde le type de ses éléments (utile pour les listes vides). */
    public record ListTag(byte type, List<Object> items) {
    }

    /** Lit un fichier NBT compressé (gzip) : le compound racine. */
    public static Map<String, Object> readCompressed(InputStream in) throws IOException {
        DataInputStream data = new DataInputStream(new GZIPInputStream(in));
        byte type = data.readByte();
        if (type != 10) {
            throw new IOException("racine NBT inattendue : " + type);
        }
        data.readUTF();
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) read(data, type, 0);
        return root;
    }

    /** Écrit un compound racine (nom vide) en NBT compressé (gzip). */
    public static byte[] writeCompressed(Map<String, Object> root) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeByte(10);
            out.writeUTF("");
            write(out, root);
        }
        return bytes.toByteArray();
    }

    private static Object read(DataInputStream in, byte type, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("NBT trop profond");
        }
        switch (type) {
            case 1:
                return in.readByte();
            case 2:
                return in.readShort();
            case 3:
                return in.readInt();
            case 4:
                return in.readLong();
            case 5:
                return in.readFloat();
            case 6:
                return in.readDouble();
            case 7: {
                byte[] a = new byte[length(in)];
                in.readFully(a);
                return a;
            }
            case 8:
                return in.readUTF();
            case 9: {
                byte inner = in.readByte();
                int n = length(in);
                List<Object> items = new ArrayList<>(Math.min(n, 4096));
                for (int i = 0; i < n; i++) {
                    items.add(read(in, inner, depth + 1));
                }
                return new ListTag(inner, items);
            }
            case 10: {
                Map<String, Object> map = new LinkedHashMap<>();
                while (true) {
                    byte t = in.readByte();
                    if (t == 0) {
                        return map;
                    }
                    String name = in.readUTF();
                    map.put(name, read(in, t, depth + 1));
                }
            }
            case 11: {
                int[] a = new int[length(in)];
                for (int i = 0; i < a.length; i++) {
                    a[i] = in.readInt();
                }
                return a;
            }
            case 12: {
                long[] a = new long[length(in)];
                for (int i = 0; i < a.length; i++) {
                    a[i] = in.readLong();
                }
                return a;
            }
            default:
                throw new IOException("type NBT inconnu : " + type);
        }
    }

    private static int length(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 16_777_216) {
            throw new IOException("longueur NBT invalide : " + n);
        }
        return n;
    }

    static byte typeOf(Object value) {
        if (value instanceof Byte) {
            return 1;
        } else if (value instanceof Short) {
            return 2;
        } else if (value instanceof Integer) {
            return 3;
        } else if (value instanceof Long) {
            return 4;
        } else if (value instanceof Float) {
            return 5;
        } else if (value instanceof Double) {
            return 6;
        } else if (value instanceof byte[]) {
            return 7;
        } else if (value instanceof String) {
            return 8;
        } else if (value instanceof ListTag) {
            return 9;
        } else if (value instanceof Map<?, ?>) {
            return 10;
        } else if (value instanceof int[]) {
            return 11;
        } else if (value instanceof long[]) {
            return 12;
        }
        throw new IllegalArgumentException("valeur NBT non gérée : " + value.getClass());
    }

    private static void write(DataOutputStream out, Object value) throws IOException {
        switch (typeOf(value)) {
            case 1 -> out.writeByte((Byte) value);
            case 2 -> out.writeShort((Short) value);
            case 3 -> out.writeInt((Integer) value);
            case 4 -> out.writeLong((Long) value);
            case 5 -> out.writeFloat((Float) value);
            case 6 -> out.writeDouble((Double) value);
            case 7 -> {
                byte[] a = (byte[]) value;
                out.writeInt(a.length);
                out.write(a);
            }
            case 8 -> out.writeUTF((String) value);
            case 9 -> {
                ListTag list = (ListTag) value;
                out.writeByte(list.items().isEmpty() ? 0 : list.type());
                out.writeInt(list.items().size());
                for (Object item : list.items()) {
                    write(out, item);
                }
            }
            case 10 -> {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                    out.writeByte(typeOf(e.getValue()));
                    out.writeUTF((String) e.getKey());
                    write(out, e.getValue());
                }
                out.writeByte(0);
            }
            case 11 -> {
                int[] a = (int[]) value;
                out.writeInt(a.length);
                for (int v : a) {
                    out.writeInt(v);
                }
            }
            case 12 -> {
                long[] a = (long[]) value;
                out.writeInt(a.length);
                for (long v : a) {
                    out.writeLong(v);
                }
            }
            default -> throw new IllegalStateException();
        }
    }

}
