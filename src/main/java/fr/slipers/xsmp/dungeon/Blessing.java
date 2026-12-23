package fr.slipers.xsmp.dungeon;

/** Les bonus à choisir entre deux manches, pour la durée du donjon. {@code max} : combien de fois on peut le reprendre. */
public enum Blessing {
    VIGUEUR("Vigueur", "+2 cœurs", "i_coeur", "#ff6b81", 4),
    LAME("Lame affûtée", "+15 % de dégâts", "i_epee", "#ffd35c", 5),
    CELERITE("Célérité", "+10 % de vitesse\net de cadence", "i_souffle", "#9edcff", 3),
    SANGSUE("Sangsue", "Tes coups te\nrendent de la vie", "i_goutte", "#ff5e8a", 3),
    CARAPACE("Carapace", "-12 % de dégâts\nreçus", "i_bouclier", "#7bed9f", 4),
    FOUDRE("Foudre", "1 coup sur 5 frappe\n3 créatures", "i_eclair", "#ffe066", 3),
    EPINES("Épines", "Renvoie une part\ndes coups reçus", "i_epines", "#5fbf5f", 3),
    SOUFFLE("Second souffle", "Te relève une fois,\naussitôt", "i_phenix", "#ffcf5c", 2),
    MOISSON("Moisson", "Chaque créature\nabattue te soigne", "i_feuille", "#e8c35a", 3),
    ADRENALINE("Adrénaline", "Blessé, tu frappes\n30 % plus fort", "i_flamme", "#ff8a3c", 2),
    GIVRE("Givre", "Tes coups\nralentissent", "i_flocon", "#7fe7ff", 2),
    CHASSEUR("Chasseur", "+25 % de dégâts\nà distance", "i_arc", "#c79bff", 4);

    public final String label;
    public final String description;
    /** Son icône, dans le kit des menus. */
    public final String icon;
    public final String color;
    final int max;

    Blessing(String label, String description, String icon, String color, int max) {
        this.label = label;
        this.description = description;
        this.icon = icon;
        this.color = color;
        this.max = max;
    }
}
