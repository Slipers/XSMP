package fr.slipers.xsmp.discord;

import org.bukkit.Material;

/**
 * Notifications que l'on peut envoyer sur le webhook Discord (activables une par une dans le GUI).
 */
public enum DiscordEvent {

    SERVER_START("Démarrage du serveur", Material.LIME_CONCRETE, 0x57F287, true),
    SERVER_STOP("Arrêt du serveur", Material.RED_CONCRETE, 0xED4245, true),
    OPEN("Ouverture au public", Material.OAK_DOOR, 0x57F287, true),
    CLOSE("Fermeture au public", Material.IRON_DOOR, 0xED4245, true),
    RESTART("Redémarrages", Material.RESPAWN_ANCHOR, 0xFEE75C, true),
    BACKUP("Sauvegardes", Material.CHEST, 0x5865F2, false),
    UPDATE("Mises à jour du plugin", Material.EXPERIENCE_BOTTLE, 0xEB459E, true),
    JOIN("Connexions", Material.LIME_DYE, 0x57F287, false),
    QUIT("Déconnexions", Material.GRAY_DYE, 0x99AAB5, false),
    FIRST_JOIN("Nouveaux joueurs", Material.CAKE, 0xF1C40F, true),
    DEATH("Morts", Material.SKELETON_SKULL, 0x4F545C, true),
    MINORANT("Nouveau Minorant", Material.WITHER_SKELETON_SKULL, 0xB87DFF, true),
    ADVANCEMENT("Progrès (advancements)", Material.KNOWLEDGE_BOOK, 0xF1C40F, true),
    CHAT("Messages du chat", Material.PAPER, 0x2B2D31, false),
    ANNOUNCE("Annonces (/annonce)", Material.GOAT_HORN, 0xFFB347, true),
    TOPLUCK("Alertes TopLuck (x-ray ?)", Material.DIAMOND_ORE, 0xFF7A59, true),
    STAKE_DUEL("Duels à enjeu", Material.NETHERITE_SWORD, 0xFF5C9E, true);

    private final String label;
    private final Material icon;
    private final int color;
    private final boolean defaultOn;

    DiscordEvent(String label, Material icon, int color, boolean defaultOn) {
        this.label = label;
        this.icon = icon;
        this.color = color;
        this.defaultOn = defaultOn;
    }

    public String label() {
        return label;
    }

    public Material icon() {
        return icon;
    }

    public int color() {
        return color;
    }

    public boolean defaultOn() {
        return defaultOn;
    }
}
