package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.schedule.OpenWindow;
import fr.slipers.xsmp.schedule.Schedule;
import fr.slipers.xsmp.schedule.WeekTime;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.dialog.DialogResponseView;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;

/**
 * Édition d'un créneau (menu vanilla) : jour, heure et minutes de l'ouverture et de la fermeture,
 * enregistrés au clic sur « Enregistrer ».
 */
public final class WindowEditorMenu extends Screen {

    private final int index;
    private final OpenWindow draft;

    public WindowEditorMenu(XSMPPlugin plugin, Player viewer, int index, OpenWindow draft) {
        super(plugin, viewer);
        this.index = index;
        this.draft = draft;
    }

    @Override
    protected String title() {
        return index < 0 ? "<gold><bold>Nouveau créneau" : "<gold><bold>Créneau n°" + (index + 1);
    }

    @Override
    protected Screen back() {
        return new ScheduleMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        text("<gray>Le serveur est <green>ouvert à tous</green> de l'ouverture à la fermeture.",
                "<dark_gray>Actuellement : " + draft.start().display() + " → " + draft.end().display()
                        + (draft.isValid() ? " (" + Durations.formatLong(draft.durationMinutes() * 60L) + ")" : ""));
        inputs("start", "<green>Ouverture", draft.start());
        inputs("end", "<red>Fermeture", draft.end());
        submit(Icon.gui("icon/checkmark"), "<green>Enregistrer", this::save);
        if (index >= 0) {
            button(Icon.of(Material.LAVA_BUCKET), "<red>Supprimer", List.of("<gray>Supprime ce créneau du planning."),
                    () -> confirm("Supprimer le créneau n°" + (index + 1) + " ?", List.of("<gray>" + draft.start().display() + " → " + draft.end().display()),
                            "<red>Supprimer", () -> {
                                plugin.data().schedule().remove(index);
                                plugin.data().save();
                                plugin.access().scheduleChanged();
                                ScheduleMenu menu = new ScheduleMenu(plugin, viewer);
                                menu.done("Créneau supprimé.");
                            }));
        }
    }

    private void inputs(String key, String label, WeekTime time) {
        List<String[]> days = new ArrayList<>();
        for (DayOfWeek d : DayOfWeek.values()) {
            days.add(new String[]{d.name(), WeekTime.dayName(d)});
        }
        choiceInput(key + "_day", label + " <gray>: jour", days, time.day().name());
        sliderInput(key + "_hour", "<gray>Heure", 0, 23, 1, time.hour(), "%s : %s h");
        sliderInput(key + "_min", "<gray>Minutes", 0, 59, 1, time.minute(), "%s : %s");
    }

    private static WeekTime read(DialogResponseView view, String key, WeekTime fallback) {
        if (view == null) {
            return fallback;
        }
        DayOfWeek day = fallback.day();
        try {
            String d = view.getText(key + "_day");
            if (d != null) {
                day = DayOfWeek.valueOf(d);
            }
        } catch (IllegalArgumentException ignored) {
            // jour inchangé
        }
        Float h = view.getFloat(key + "_hour");
        Float m = view.getFloat(key + "_min");
        int hour = h == null ? fallback.hour() : Math.max(0, Math.min(23, Math.round(h)));
        int minute = m == null ? fallback.minute() : Math.max(0, Math.min(59, Math.round(m)));
        return WeekTime.of(day, hour, minute);
    }

    private void save(DialogResponseView view) {
        OpenWindow window = new OpenWindow(read(view, "start", draft.start()), read(view, "end", draft.end()));
        if (!window.isValid()) {
            playError();
            WindowEditorMenu again = new WindowEditorMenu(plugin, viewer, index, window);
            again.flash("<red>✖ L'ouverture et la fermeture ne peuvent pas être identiques.");
            again.open();
            return;
        }
        Schedule schedule = plugin.data().schedule();
        if (index < 0) {
            if (schedule.size() >= Schedule.MAX_WINDOWS) {
                new ScheduleMenu(plugin, viewer).fail("Nombre maximum de créneaux atteint.");
                return;
            }
            schedule.add(window);
        } else {
            schedule.set(index, window);
        }
        plugin.data().save();
        AccessManager access = plugin.access();
        access.scheduleChanged();
        Text.send(viewer, "<prefix><green>Créneau enregistré : <white>" + window.start().display() + "</white> → <white>" + window.end().display() + "</white>.");
        if (access.mode() == AccessMode.AUTO && access.isUnplannedClosing()) {
            Text.send(viewer, "<prefix><yellow>⚠ On est hors créneau : les joueurs hors whitelist seront déconnectés dans "
                    + plugin.getConfig().getLong("access.unplanned-close-delay", 15) + " secondes.");
        }
        new ScheduleMenu(plugin, viewer).done("Créneau enregistré : " + window.start().display() + " → " + window.end().display() + ".");
    }

    @Override
    protected int buttonWidth() {
        return 150;
    }
}
