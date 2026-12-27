package fr.slipers.xsmp.claim;

import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import java.util.ArrayList;
import java.util.List;

/** Le « Traité de l'Arpenteur » : livre donné aux joueurs, qui raconte la légende des autels et explique le rituel des claims (sans coordonnées). */
public final class RitualBook {

    public static final String TITLE = "Traité de l'Arpenteur";
    public static final String AUTHOR = "Le Géomètre";

    private static final String H = "<dark_purple><bold>";
    private static final String GOLD = "<#8a5a00>";
    private static final String SOFT = "<dark_gray>";

    /** Ce que le livre doit dire (réglages actuels du serveur). Pas de coordonnées : la boussole mène à l'autel. */
    public record Settings(String item, int creditsPerItem, int chunkCost, int members, boolean nightOnly,
                           List<String> tiers, int creditsPerTier, boolean battle, int passageHours) {

        /** Réglages par défaut pour les paliers, les gardiens et le passage. */
        public Settings(String item, int creditsPerItem, int chunkCost, int members, boolean nightOnly) {
            this(item, creditsPerItem, chunkCost, members, nightOnly,
                    List.of("32 × Lingot de fer", "64 × Lingot de fer", "128 × Lingot de fer", "256 × Lingot de fer",
                            "512 × Lingot de fer", "1024 × Lingot de fer", "32 × Diamant"), RitualTiers.CREDITS, true, 24);
        }
    }

    private RitualBook() {
    }

    /** Pages du livre (MiniMessage). */
    public static List<String> pages(Settings s) {
        List<String> pages = new ArrayList<>();
        pages.add("\n" + H + "  Traité de\nl'Arpenteur</bold></dark_purple>\n\n" + SOFT + "ou comment une étoile devient un territoire\n\n"
                + "<dark_gray>    ✦  ✦  ✦\n\n<italic>Recopié par le Géomètre, pour qui veut borner la terre.");
        pages.add(H + "La légende</bold></dark_purple>\n\nIl y a longtemps, un géomètre arpenta ce monde avec un compas tombé du ciel.\n\n"
                + "Là où il planta sa pointe, il bâtit un observatoire de quartz et de cuivre.");
        pages.add("Depuis, nul ne borne la terre sans l'accord des étoiles.\n\nL'autel attend ceux qui lui offrent "
                + GOLD + Text.escape(article(s.item())) + "</#8a5a00>.\n\n" + SOFT + "Ta boussole pointe vers lui : suis-la.");
        pages.add(H + "L'autel s'use</bold></dark_purple>\n\nChaque offrande, réussie ou non, et chaque passage du compas l'usent un peu plus.\n\n"
                + "La première le brise : une " + GOLD + "météorite</#8a5a00> traverse le ciel et en bâtit un nouveau, loin de là, au cœur d'un sanctuaire doré.");
        pages.add("Les boussoles ne pointent que vers l'" + GOLD + "autel intact</#8a5a00> : lui seul accepte une étoile.\n\n"
                + "Brisé, il entend encore les paliers. Après la troisième usure, plus que le passage ; à la quatrième, il tombe en ruines pour de bon.");
        StringBuilder rite = new StringBuilder(H + "Le rituel</bold></dark_purple>\n\n");
        int step = 1;
        rite.append(step++).append(". Va à l'autel intact").append(s.nightOnly() ? ", de nuit." : ".").append('\n');
        if (s.members() > 1) {
            rite.append(step++).append(". Viens avec ").append(s.members() == 2 ? "un autre membre" : (s.members() - 1) + " autres membres")
                    .append(" de ta faction (seul si tu joues solo).\n");
        }
        rite.append(step).append(". Jette ton étoile sur la magnétite, au centre.");
        pages.add(rite.toString());
        if (s.battle()) {
            pages.add("L'étoile s'élève, les quatre piliers s'éveillent un à un...\n\nMais l'autel se défend : ses " + GOLD + "gardiens</#8a5a00> surgissent. "
                    + "Restez près de lui et défendez l'offrande.");
            pages.add(H + "Les gardiens</bold></dark_purple>\n\nTrois vagues :\n" + SOFT + "•</dark_gray> les morts ;\n" + SOFT + "•</dark_gray> les gardiens d'acier ;\n"
                    + SOFT + "•</dark_gray> " + GOLD + "L'Arpenteur Spectral</#8a5a00>, le tout premier géomètre.\n\n"
                    + "<dark_red>Si tous tombent, l'offrande est perdue.");
            pages.add("Vainquez-les : le ciel scelle le pacte.\n\nTa faction reçoit " + GOLD + s.creditsPerItem() + " crédits</#8a5a00>, et celui qui a jeté "
                    + "l'étoile le " + GOLD + "Compas du Géomètre</#8a5a00>.");
        } else {
            pages.add("L'étoile s'élève, les quatre piliers s'éveillent un à un... puis le ciel scelle le pacte.\n\n"
                    + "Ta faction reçoit " + GOLD + s.creditsPerItem() + " crédits</#8a5a00>, et toi le " + GOLD + "Compas du Géomètre</#8a5a00>.");
        }
        if (!s.tiers().isEmpty()) {
            StringBuilder tiers = new StringBuilder(H + "Les paliers</bold></dark_purple>\n\nPuis l'autel demande :\n");
            int shown = Math.min(7, s.tiers().size());
            for (int i = 0; i < shown; i++) {
                tiers.append(SOFT).append(i + 1).append(".</dark_gray> ").append(Text.escape(s.tiers().get(i).replace(" × ", "× "))).append('\n');
            }
            if (s.tiers().size() > shown) {
                tiers.append(SOFT).append("…\n");
            }
            tiers.append(GOLD).append('+').append(s.creditsPerTier()).append(" crédit").append(s.creditsPerTier() > 1 ? "s" : "").append(" chacun.</#8a5a00>");
            pages.add(tiers.toString());
            pages.add("Après le dernier palier, l'offrande reste la même.\n\nLes paliers s'offrent à " + GOLD + "n'importe quel autel</#8a5a00> "
                    + "qui les entend encore. À plusieurs, vos offrandes s'additionnent" + (s.battle() ? ", et chacune se défend comme l'étoile" : "") + ".\n\n"
                    + SOFT + "Tes paliers : /claim.");
        }
        pages.add(H + "Le bornage</bold></dark_purple>\n\nCompas en main :\n" + SOFT + "•</dark_gray> clic droit : ajoute ou retire le chunk où tu es ;\n"
                + SOFT + "•</dark_gray> accroupi + clic droit : ta sélection et l'envoi.\n\nUn chunk coûte " + GOLD + s.chunkCost()
                + " crédit" + (s.chunkCost() > 1 ? "s" : "") + "</#8a5a00>.");
        pages.add("Ton territoire doit rester d'un seul tenant.\n\nSeul celui qui a fait le rituel peut envoyer la demande.\n\n"
                + SOFT + "Compas perdu ? Clic droit sur la magnétite d'un autel.");
        pages.add(H + "Le passage</bold></dark_purple>\n\nUn arpenteur peut confier son compas à un autre membre : à un autel, compas en main, "
                + "clic droit sur la magnétite.\n\nL'héritier doit accepter. Le passage use l'autel, lui aussi." + (s.passageHours() > 0 ? "\n\n" + SOFT + "Un passage par faction toutes les "
                + s.passageHours() + " h." : ""));
        pages.add(H + "Le jugement</bold></dark_purple>\n\nLes admins examinent ta demande.\n\n<dark_green>Acceptée</dark_green> : la terre est à vous, protégée.\n\n"
                + "<dark_red>Refusée</dark_red> : l'offrande t'est rendue, le pacte est rompu. Il faudra refaire le rituel.");
        pages.add("Les crédits non utilisés restent : reviens agrandir ton territoire avec ton compas.\n\nSuis ta demande avec "
                + "<dark_purple>/claim</dark_purple>.\n\n\n" + SOFT + "<italic>Que tes frontières soient droites.");
        return pages;
    }

    /** « une Étoile du Nether », « un Cœur de la mer »... */
    static String article(String item) {
        String lower = item.toLowerCase(java.util.Locale.ROOT);
        boolean feminine = lower.startsWith("étoile") || lower.startsWith("balise") || lower.startsWith("élytre");
        boolean plural = lower.endsWith("s") && !lower.endsWith("us");
        return (plural ? "des " : feminine ? "une " : "un ") + item;
    }

    public static ItemStack create(Settings s) {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle(TITLE);
        meta.setAuthor(AUTHOR);
        List<Component> pages = new ArrayList<>();
        for (String page : pages(s)) {
            pages.add(Text.mm(page));
        }
        meta.addPages(pages.toArray(Component[]::new));
        book.setItemMeta(meta);
        return book;
    }
}
