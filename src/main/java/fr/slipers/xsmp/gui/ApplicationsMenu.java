package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Liste des candidatures (en attente, acceptées, refusées, toutes), une tête de joueur par dossier.
 */
public final class ApplicationsMenu extends Menu {

    public enum Filter {
        PENDING("En attente", Material.CLOCK, "#ffd23f"),
        ACCEPTED("Acceptées", Material.LIME_DYE, ApplicationManager.GREEN),
        REFUSED("Refusées", Material.RED_DYE, "#ff5e62"),
        ALL("Toutes", Material.BOOKSHELF, ApplicationManager.BLUE);

        final String label;
        final Material icon;
        final String color;

        Filter(String label, Material icon, String color) {
            this.label = label;
            this.icon = icon;
            this.color = color;
        }

        boolean matches(Application a) {
            return switch (this) {
                case PENDING -> a.status() == Application.Status.PENDING;
                case ACCEPTED -> a.status() == Application.Status.ACCEPTED;
                case REFUSED -> a.status() == Application.Status.REFUSED;
                case ALL -> a.status() != Application.Status.DRAFT || a.attempts() > 0;
            };
        }
    }

    private static final int[] TAB_SLOTS = {1, 2, 6, 7};
    private static final int PER_PAGE = 36;

    private final Filter filter;
    private final int page;

    public ApplicationsMenu(XSMPPlugin plugin, Player viewer, Filter filter, int page) {
        super(plugin, viewer);
        this.filter = filter;
        this.page = Math.max(0, page);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<" + ApplicationManager.PINK + "><bold>Candidatures</bold></" + ApplicationManager.PINK + "> <dark_gray>• " + filter.label;
    }

    @Override
    protected Menu copy() {
        return new ApplicationsMenu(plugin, viewer, filter, page);
    }

    private List<Application> list(Filter f) {
        List<Application> list = new ArrayList<>();
        for (Application a : plugin.applications().applications()) {
            if (f.matches(a)) {
                list.add(a);
            }
        }
        if (f == Filter.PENDING) {
            list.sort(Comparator.comparingLong(Application::submittedAt));
        } else {
            list.sort(Comparator.comparingLong((Application a) -> Math.max(a.decidedAt(), a.submittedAt())).reversed());
        }
        return list;
    }

    @Override
    protected void build() {
        ApplicationManager apps = plugin.applications();

        // ── Onglets ──
        Filter[] filters = Filter.values();
        for (int i = 0; i < filters.length; i++) {
            Filter f = filters[i];
            int count = list(f).size();
            boolean current = f == filter;
            var item = Items.amount(Items.item(f.icon, "<" + f.color + "><bold>" + f.label + "</bold></" + f.color + "> <gray>(" + count + ")",
                    current ? List.of("<white>▶ Onglet affiché") : List.of("<yellow>▸ Clic pour afficher")), Math.max(1, count));
            set(TAB_SLOTS[i], current ? Items.glow(item) : item, click -> {
                if (!current) {
                    navigate(new ApplicationsMenu(plugin, viewer, f, 0));
                }
            });
        }

        // ── En-tête ──
        boolean enabled = apps.enabled();
        List<String> head = new ArrayList<>();
        head.add(enabled ? "<green>● Candidatures activées" : "<red>● Candidatures désactivées");
        head.add("<gray>En attente : <white>" + apps.pending().size());
        head.add("");
        head.add("<gray>Une nouvelle candidature arrive ici en direct,");
        head.add("<gray>avec un message, un title et un son pour te prévenir.");
        set(4, Items.glow(Items.item(Material.WRITABLE_BOOK, "<gradient:#ffb347:#ff5e62><bold>✦ Candidatures</bold></gradient>", head)));

        // ── Dossiers ──
        List<Application> list = list(filter);
        int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE);
        int current = Math.min(page, pages - 1);
        for (int slot = 9; slot < 45; slot++) {
            clear(slot);
        }
        if (list.isEmpty()) {
            set(22, Items.item(Material.FEATHER, "<gray>Aucune candidature ici",
                    filter == Filter.PENDING ? List.of("<dark_gray>Tu seras prévenu dès qu'un joueur", "<dark_gray>enverra sa candidature.") : List.of()));
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < PER_PAGE; i++) {
            int idx = current * PER_PAGE + i;
            if (idx >= list.size()) {
                break;
            }
            Application a = list.get(idx);
            set(9 + i, head(a, now), click -> navigate(new ApplicationMenu(plugin, viewer, a)));
        }

        // ── Bas ──
        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS)));
        if (current > 0) {
            set(48, Items.item(Material.SPECTRAL_ARROW, "<yellow>◀ Page précédente"), click -> navigate(new ApplicationsMenu(plugin, viewer, filter, current - 1)));
        }
        set(49, Items.item(Material.SUNFLOWER, "<yellow>Actualiser", "<gray>Page " + (current + 1) + "/" + pages), click -> refresh());
        if (current < pages - 1) {
            set(50, Items.item(Material.SPECTRAL_ARROW, "<yellow>Page suivante ▶"), click -> navigate(new ApplicationsMenu(plugin, viewer, filter, current + 1)));
        }
        set(53, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }

    private org.bukkit.inventory.ItemStack head(Application a, long now) {
        ApplicationManager apps = plugin.applications();
        List<String> lore = new ArrayList<>();
        lore.add("<dark_gray>Candidature #" + a.number());
        lore.add(Bukkit.getPlayer(a.uuid()) != null ? "<green>● En ligne" : "<gray>● Hors ligne");
        lore.add("");
        switch (a.status()) {
            case PENDING -> {
                lore.add("<gray>État : <" + a.stage().color() + ">" + a.stage().shortLabel());
                lore.add("<gray>Envoyée " + ago(a.submittedAt(), now));
                if (a.seenBy() != null) {
                    lore.add("<gray>Consultée par <white>" + Text.escape(a.seenBy()));
                }
                long bad = a.answers().stream().filter(Application.Answer::refused).count();
                if (bad > 0) {
                    lore.add("<red>⚠ " + bad + " réponse(s) éliminatoire(s)");
                }
            }
            case ACCEPTED -> {
                Faction f = apps.faction(a.faction());
                lore.add("<green>✔ Acceptée</green> <gray>par <white>" + Text.escape(String.valueOf(a.decidedBy())));
                lore.add("<gray>" + capital(ago(a.decidedAt(), now)));
                lore.add("<gray>Faction : " + (f == null ? "<white>aucune" : f.tag()));
            }
            case REFUSED -> {
                lore.add("<red>✖ Refusée</red> <gray>par <white>" + Text.escape(String.valueOf(a.decidedBy())));
                lore.add("<gray>" + capital(ago(a.decidedAt(), now)));
                if (a.reason() != null) {
                    lore.add("<gray>Motif : <white>" + Text.escape(a.reason()));
                }
                lore.add("<gray>Recandidature : " + reapply(a, now));
            }
            case DRAFT -> lore.add("<gray>Formulaire en cours de remplissage");
        }
        if (a.adminNote() != null) {
            lore.add("<dark_gray>Note : " + Text.escape(a.adminNote()));
        }
        lore.add("");
        lore.add("<yellow>▸ Clic pour ouvrir la candidature");
        String color = switch (a.status()) {
            case PENDING -> a.stage().color();
            case ACCEPTED -> ApplicationManager.GREEN;
            case REFUSED -> "#ff5e62";
            case DRAFT -> "#aaaaaa";
        };
        var item = Items.head(a.uuid(), a.name(), "<" + color + "><bold>" + Text.escape(a.name()), lore);
        return a.status() == Application.Status.PENDING && a.seenAt() == 0 ? Items.glow(item) : item;
    }

    static String ago(long at, long now) {
        if (at <= 0) {
            return "à une date inconnue";
        }
        long s = Math.max(0, (now - at) / 1000);
        return s < 60 ? "à l'instant" : "il y a " + Durations.formatLong(s < 3600 ? s / 60 * 60 : s / 3600 * 3600);
    }

    static String reapply(Application a, long now) {
        long at = a.reapplyAt();
        if (at == Application.NEVER) {
            return "<red>jamais";
        }
        if (at > now) {
            return "<gold>dans " + Durations.formatLong(Math.max(60, (at - now) / 1000 / 60 * 60));
        }
        return "<green>possible";
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
