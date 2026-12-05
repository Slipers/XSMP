package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.schedule.OpenWindow;
import fr.slipers.xsmp.schedule.Schedule;
import fr.slipers.xsmp.schedule.WeekTime;
import fr.slipers.xsmp.util.Durations;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.util.List;

/** Horaires d'ouverture (menu vanilla) : la semaine en un coup d'œil et la liste des créneaux. */
public final class ScheduleMenu extends Screen {

    public ScheduleMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<gold><bold>Horaires d'ouverture";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.SERVER);
    }

    @Override
    protected void build() {
        AccessManager access = plugin.access();
        Schedule schedule = plugin.data().schedule();
        ZonedDateTime now = access.now();
        text("<gray>Il est <white>" + WeekTime.dayName(now.getDayOfWeek()) + " " + String.format("%02d:%02d", now.getHour(), now.getMinute())
                        + "</white> <dark_gray>(" + access.zone().getId() + ")",
                "<gray>Pendant un créneau : <green>ouvert à tous</green>. En dehors : <red>whitelist</red>.");
        if (access.mode() != AccessMode.AUTO) {
            text("<gold>⚠ Mode « " + access.mode().label() + " » : le planning est ignoré.");
        }
        text("");
        for (DayOfWeek day : DayOfWeek.values()) {
            int open = schedule.openMinutes(day);
            List<String> segments = schedule.daySegments(day);
            String state = segments.isEmpty() ? "<red>fermé" : open == 1440 ? "<green>ouvert toute la journée"
                    : "<green>" + String.join("<dark_gray>, <green>", segments);
            boolean today = day == now.getDayOfWeek();
            text((today ? "<yellow>▶ " : "<dark_gray>• ") + "<white>" + WeekTime.dayName(day) + " <dark_gray>: " + state);
        }

        List<OpenWindow> windows = schedule.windows();
        for (int i = 0; i < windows.size(); i++) {
            OpenWindow w = windows.get(i);
            int index = i;
            button(Icon.of(Material.LIME_DYE), "<green>n°" + (i + 1) + " <white>" + w.start().display() + " → " + w.end().display(), List.of(
                    "<gray>Ouverture : <green>" + w.start().display(),
                    "<gray>Fermeture : <red>" + w.end().display(),
                    "<gray>Durée : <white>" + Durations.formatLong(w.durationMinutes() * 60L),
                    "", "<yellow>▸ Clic pour modifier ou supprimer"), () -> new WindowEditorMenu(plugin, viewer, index, w).open());
        }
        if (windows.size() < Schedule.MAX_WINDOWS) {
            button(Icon.of(Material.CLOCK), "<green>＋ Ajouter un créneau", List.of("<gray>Crée un nouveau créneau d'ouverture."),
                    () -> new WindowEditorMenu(plugin, viewer, -1,
                            new OpenWindow(WeekTime.of(DayOfWeek.SATURDAY, 14, 0), WeekTime.of(DayOfWeek.SATURDAY, 22, 0))).open());
        }
    }

    @Override
    protected int buttonWidth() {
        return 200;
    }

    @Override
    protected int columns() {
        return 1;
    }
}
