package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Application;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.apply.Faction;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Liste des candidatures (menu vanilla) : en attente, acceptées, refusées, toutes ; une tête de joueur par dossier.
 */
public final class ApplicationsMenu extends Screen {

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

    private static final int PER_PAGE = 20;

    private final Filter filter;
    private final int page;

    public ApplicationsMenu(XSMPPlugin plugin, Player viewer, Filter filter, int page) {
        super(plugin, viewer);
        this.filter = filter;
        this.page = Math.max(0, page);
    }

    @Override
    protected String title() {
        return "<" + ApplicationManager.PINK + "><bold>Candidatures</bold> <dark_gray>• <" + filter.color + ">" + filter.label;
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.APPLICATIONS);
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
        List<Application> list = list(filter);
        int pages = pages(list.size(), PER_PAGE);
        int current = Math.min(page, pages - 1);
        text((apps.enabled() ? "<green>● Candidatures activées" : "<red>● Candidatures désactivées") + " <dark_gray>• <gray>en attente : <white>" + apps.pending().size()
                        + (pages > 1 ? " <dark_gray>• page " + (current + 1) + "/" + pages : ""),
                "<dark_gray>Une nouvelle candidature arrive en direct (message, titre et son).");
        if (list.isEmpty()) {
            text("", "<gray>Aucune candidature ici." + (filter == Filter.PENDING ? " <dark_gray>Tu seras prévenu dès qu'un joueur en enverra une." : ""));
        }
        long now = System.currentTimeMillis();
        for (Application a : slice(list, current, PER_PAGE)) {
            String color = switch (a.status()) {
                case PENDING -> a.stage().color();
                case ACCEPTED -> ApplicationManager.GREEN;
                case REFUSED -> "#ff5e62";
                case DRAFT -> "#aaaaaa";
            };
            boolean unseen = a.status() == Application.Status.PENDING && a.seenAt() == 0;
            boolean reply = a.status() == Application.Status.PENDING && a.unreadByStaff() > 0;
            button(Icon.head(a.uuid()), "<" + color + ">" + Text.escape(a.name()) + (unseen ? " <" + ApplicationManager.PINK + ">●" : "")
                    + (reply ? " <gold>✉" : "")
                    + " <dark_gray>#" + a.number(), tooltip(a, now), () -> new ApplicationMenu(plugin, viewer, a).open());
        }
        pager(current, pages, p -> new ApplicationsMenu(plugin, viewer, filter, p).open());
        for (Filter f : Filter.values()) {
            if (f != filter) {
                int count = list(f).size();
                button(Icon.of(f.icon), "<" + f.color + ">" + f.label + " <gray>(" + count + ")", () -> new ApplicationsMenu(plugin, viewer, f, 0).open());
            }
        }
        button(Icon.gui("icon/info"), "<yellow>⟳ Actualiser", this::refresh);
    }

    private List<String> tooltip(Application a, long now) {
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
                int unread = a.unreadByStaff();
                if (unread > 0) {
                    lore.add("<gold>✉ " + unread + " réponse(s) à lire");
                } else if (!a.messages().isEmpty()) {
                    lore.add("<gray>✉ " + a.messages().size() + " message(s) échangé(s)");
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
        return lore;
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

    static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
