package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.schedule.OpenWindow;
import fr.slipers.xsmp.schedule.Schedule;
import fr.slipers.xsmp.schedule.WeekTime;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Liste des créneaux d'ouverture + aperçu de la semaine.
 */
public final class ScheduleMenu extends Menu {

    private static final int[] WINDOW_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private static final int[] DAY_SLOTS = {37, 38, 39, 40, 41, 42, 43};

    public ScheduleMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        return "<dark_gray>Horaires d'ouverture";
    }

    @Override
    protected void build() {
        AccessManager access = plugin.access();
        Schedule schedule = plugin.data().schedule();
        ZonedDateTime now = access.now();

        List<String> headerLore = new ArrayList<>();
        headerLore.add("<gray>Il est <white>" + WeekTime.dayName(now.getDayOfWeek()) + " " + String.format("%02d:%02d", now.getHour(), now.getMinute())
                + "</white> <dark_gray>(" + access.zone().getId() + ")");
        headerLore.add("");
        headerLore.add("<gray>Pendant un créneau : <green>ouvert à tous</green>.");
        headerLore.add("<gray>En dehors : <red>whitelist uniquement</red>.");
        if (access.mode() != AccessMode.AUTO) {
            headerLore.add("");
            headerLore.add("<gold>⚠ Mode actuel : " + access.mode().label());
            headerLore.add("<gold>  Le planning est ignoré tant que le mode");
            headerLore.add("<gold>  n'est pas sur « Planning automatique ».");
        }
        set(4, Items.item(Material.CLOCK, "<gold><bold>Horaires d'ouverture", headerLore));

        List<OpenWindow> windows = schedule.windows();
        for (int i = 0; i < windows.size() && i < WINDOW_SLOTS.length; i++) {
            OpenWindow w = windows.get(i);
            int index = i;
            List<String> lore = List.of(
                    "<gray>Ouverture : <green>" + w.start().display(),
                    "<gray>Fermeture : <red>" + w.end().display(),
                    "<gray>Durée : <white>" + Durations.formatLong(w.durationMinutes() * 60L),
                    "",
                    "<yellow>▸ Clic gauche : modifier",
                    "<red>▸ Shift + clic droit : supprimer");
            set(WINDOW_SLOTS[i], Items.amount(Items.item(Material.LIME_STAINED_GLASS, "<green><bold>Créneau n°" + (i + 1), lore), i + 1), click -> {
                if (click == ClickType.SHIFT_RIGHT) {
                    schedule.remove(index);
                    plugin.data().save();
                    access.scheduleChanged();
                    Text.send(viewer, "<prefix><gray>Créneau n°" + (index + 1) + " supprimé.");
                    refresh();
                } else if (click.isLeftClick()) {
                    navigate(new WindowEditorMenu(plugin, viewer, index, w));
                }
            });
        }

        // Aperçu jour par jour
        for (DayOfWeek day : DayOfWeek.values()) {
            int openMinutes = schedule.openMinutes(day);
            Material material = openMinutes == 0 ? Material.RED_CONCRETE
                    : openMinutes == 1440 ? Material.LIME_CONCRETE : Material.YELLOW_CONCRETE;
            List<String> lore = new ArrayList<>();
            List<String> segments = schedule.daySegments(day);
            if (segments.isEmpty()) {
                lore.add("<red>Fermé toute la journée");
            } else if (openMinutes == 1440) {
                lore.add("<green>Ouvert toute la journée");
            } else {
                lore.add("<gray>Ouvert :");
                segments.forEach(s -> lore.add("<green>  " + s));
            }
            boolean today = day == now.getDayOfWeek();
            set(DAY_SLOTS[day.getValue() - 1], Items.item(material,
                    "<white><bold>" + WeekTime.dayName(day) + (today ? " <yellow>(aujourd'hui)" : ""), lore));
        }

        set(45, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.SERVER)));

        if (windows.size() < Schedule.MAX_WINDOWS) {
            set(49, Items.item(Material.LIME_DYE, "<green><bold>+ Ajouter un créneau",
                            "<gray>Crée un nouveau créneau d'ouverture.", "", "<yellow>▸ Clic pour créer"),
                    click -> navigate(new WindowEditorMenu(plugin, viewer, -1,
                            new OpenWindow(WeekTime.of(DayOfWeek.SATURDAY, 14, 0), WeekTime.of(DayOfWeek.SATURDAY, 22, 0)))));
        } else {
            set(49, Items.item(Material.GRAY_DYE, "<gray>Nombre maximum de créneaux atteint"));
        }
    }
}
