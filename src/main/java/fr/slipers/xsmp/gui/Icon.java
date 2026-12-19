package fr.slipers.xsmp.gui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Material;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Petite icône affichée dans le texte d'un menu vanilla (bouton, titre, ligne) : la texture d'un objet, d'un bloc,
 * d'une icône de l'interface ou la tête d'un joueur. Le jeu la dessine lui-même, sans pack de ressources.
 */
public final class Icon {

    private static final Key ITEMS = Key.key("minecraft", "items");
    private static final Key BLOCKS = Key.key("minecraft", "blocks");
    private static final Key GUI = Key.key("minecraft", "gui");
    /** Textures d'objets et de blocs du jeu (26.4.1), pour choisir la bonne pour un Material. */
    private static volatile Set<String> sprites;

    public static final Icon NONE = new Icon(Component.empty());

    private final Component component;

    private Icon(Component component) {
        this.component = component;
    }

    public Component component() {
        return component;
    }

    public boolean isEmpty() {
        return this == NONE;
    }

    /** Texture d'objet : {@code item("diamond_sword")}. */
    public static Icon item(String name) {
        return new Icon(Component.object(ObjectContents.sprite(ITEMS, Key.key("minecraft", "item/" + name))));
    }

    /** Texture de bloc : {@code block("diamond_ore")}. */
    public static Icon block(String name) {
        return new Icon(Component.object(ObjectContents.sprite(BLOCKS, Key.key("minecraft", "block/" + name))));
    }

    /** Icône de l'interface du jeu : {@code gui("icon/checkmark")}, {@code gui("hud/heart/full")}. */
    public static Icon gui(String path) {
        return new Icon(Component.object(ObjectContents.sprite(GUI, Key.key("minecraft", path))));
    }

    /** Icône d'un effet de potion : {@code effect("speed")}. */
    public static Icon effect(String name) {
        return gui("mob_effect/" + name);
    }

    /** Icône déjà construite (ex. : une texture du pack XSMP). */
    public static Icon custom(Component component) {
        return new Icon(component);
    }

    /** Tête (avec le skin) d'un joueur. */
    public static Icon head(UUID uuid) {
        return new Icon(Component.object(ObjectContents.playerHead(uuid)));
    }

    /** Icône d'un Material : sa texture d'objet, sinon une face de son bloc. */
    public static Icon of(Material material) {
        if (material == null || material.isAir()) {
            return NONE;
        }
        String key = material.getKey().getKey().toLowerCase(Locale.ROOT);
        Set<String> known = sprites();
        if (known.isEmpty() || known.contains("item/" + key)) {
            return item(key);
        }
        if (known.contains("item/" + key + "_00")) {
            return item(key + "_00"); // horloge, boussole...
        }
        for (String suffix : new String[]{"", "_front", "_side", "_top", "_on", "_side4"}) {
            if (known.contains("block/" + key + suffix)) {
                return block(key + suffix);
            }
        }
        // Quelques blocs sans texture « à plat » (coffres, têtes, bannières...)
        String fallback = switch (key) {
            case "chest", "trapped_chest", "ender_chest", "barrel" -> "block/barrel_side";
            case "player_head", "zombie_head", "skeleton_skull", "wither_skeleton_skull", "creeper_head", "dragon_head", "piglin_head" -> "item/name_tag";
            default -> key.endsWith("_banner") ? "item/" + key.replace("_banner", "_dye") : null;
        };
        if (fallback != null && known.contains(fallback)) {
            return fallback.startsWith("item/") ? item(fallback.substring(5)) : block(fallback.substring(6));
        }
        return item("paper");
    }

    private static Set<String> sprites() {
        Set<String> s = sprites;
        if (s == null) {
            synchronized (Icon.class) {
                s = sprites;
                if (s == null) {
                    s = new HashSet<>(2200);
                    try (InputStream in = Icon.class.getResourceAsStream("/sprites.txt")) {
                        if (in != null) {
                            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                            String line;
                            while ((line = r.readLine()) != null) {
                                if (!line.isBlank()) {
                                    s.add(line.strip());
                                }
                            }
                        }
                    } catch (IOException ignored) {
                        // liste absente : on tente la texture d'objet
                    }
                    sprites = Set.copyOf(s);
                    s = sprites;
                }
            }
        }
        return s;
    }

    /** Pour les tests : la texture existe-t-elle dans le jeu ? */
    static boolean exists(String sprite) {
        return sprites().contains(sprite);
    }
}
