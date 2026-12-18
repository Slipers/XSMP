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
        if (!access.mode().followsPlanning()) {
            text("<gold>⚠ Mode « " + access.mode().label() + " » : le planning est ignoré.");
        } else if (access.mode() == AccessMode.HOLIDAYS) {
            text("<aqua>❄ Vacances : ouvert sans interruption jusqu'à " + Durations.formatDate(access.holidaysEnd(), now) + ", puis ce planning.");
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
        boolean holidays = access.mode() == AccessMode.HOLIDAYS;
        String endText = Durations.formatDate(access.holidaysEnd(), now);
        button(Icon.of(Material.SNOW_BLOCK), holidays ? "<aqua>❄ Vacances jusqu'à " + endText : "<aqua>❄ Vacances de Noël", List.of(
                "<gray>Le serveur reste ouvert sans interruption", "<gray>jusqu'à une date, puis ce planning reprend",
                "<gray>tout seul.", "", "<gray>Fin : <white>" + endText, "",
                holidays ? "<yellow>▸ Clic : changer la date ou arrêter" : "<yellow>▸ Clic : choisir la date et activer"),
                () -> askText("Vacances : jusqu'à quand ?", List.of("<gray>Le serveur reste ouvert jusqu'à cette date,",
                                "<gray>puis le planning reprend. Écris <white>stop</white> pour arrêter.",
                                "<dark_gray>Exemples : 4/1, 04/01/2027, 3/1 22h"),
                        access.holidaysEnd().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH'h'mm")), 24, 1, input -> {
                            if (input.trim().equalsIgnoreCase("stop") || input.trim().equalsIgnoreCase("off")) {
                                access.setMode(AccessMode.AUTO);
                                new ScheduleMenu(plugin, viewer).done("Vacances arrêtées : retour au planning.");
                                return null;
                            }
                            java.time.LocalDateTime end = fr.slipers.xsmp.schedule.Holidays.parse(input, now.toLocalDate());
                            if (end == null || !end.atZone(access.zone()).isAfter(now)) {
                                return "Date invalide ou passée : écris par exemple 4/1 ou 04/01/2027 0h.";
                            }
                            if (fr.slipers.xsmp.schedule.Holidays.tooFar(end, now.toLocalDateTime())) {
                                return "Date à plus de 3 mois (" + fr.slipers.xsmp.schedule.Holidays.show(end) + ") : vérifie le jour et le mois.";
                            }
                            access.startHolidays(end);
                            new ScheduleMenu(plugin, viewer).done("Vacances : ouvert jusqu'à " + Durations.formatDate(access.holidaysEnd(), access.now()) + ".");
                            return null;
                        }));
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
