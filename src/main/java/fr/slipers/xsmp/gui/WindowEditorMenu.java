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

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Édition d'un créneau : jour / heure / minutes de l'ouverture et de la fermeture.
 * Les changements ne sont appliqués qu'au clic sur « Enregistrer ».
 */
public final class WindowEditorMenu extends Menu {

    private final int index;
    private OpenWindow draft;

    public WindowEditorMenu(XSMPPlugin plugin, Player viewer, int index, OpenWindow draft) {
        super(plugin, viewer);
        this.index = index;
        this.draft = draft;
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return index < 0 ? "<dark_gray>Nouveau créneau" : "<dark_gray>Modifier le créneau n°" + (index + 1);
    }

    @Override
    protected void build() {
        buildRow(9, true);
        buildRow(27, false);

        // Résumé
        boolean valid = draft.isValid();
        List<String> summary = valid
                ? List.of("<gray>Ouvert à tous du",
                "<green>  " + draft.start().display(),
                "<gray>au",
                "<red>  " + draft.end().display(),
                "",
                "<gray>Durée : <white>" + Durations.formatLong(draft.durationMinutes() * 60L))
                : List.of("<red>L'ouverture et la fermeture sont identiques.", "<red>Change l'une des deux pour enregistrer.");
        set(22, Items.item(valid ? Material.FILLED_MAP : Material.MAP, "<white><bold>Résumé", summary));

        set(36, Items.item(Material.ARROW, "<gray>◀ Annuler", "<gray>Retour sans enregistrer."),
                click -> navigate(new ScheduleMenu(plugin, viewer)));

        set(40, Items.glow(Items.item(valid ? Material.EMERALD : Material.GRAY_DYE, valid ? "<green><bold>✔ Enregistrer" : "<gray>✔ Enregistrer",
                "<gray>Applique ce créneau au planning.")), click -> save());

        if (index >= 0) {
            set(44, Items.item(Material.LAVA_BUCKET, "<red><bold>Supprimer ce créneau", "", "<red>▸ Shift + clic pour confirmer"), click -> {
                if (click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) {
                    Text.send(viewer, "<prefix><gray>Fais <white>Shift + clic</white> pour confirmer la suppression.");
                    playError();
                    return;
                }
                plugin.data().schedule().remove(index);
                plugin.data().save();
                plugin.access().scheduleChanged();
                Text.send(viewer, "<prefix><gray>Créneau supprimé.");
                navigate(new ScheduleMenu(plugin, viewer));
            });
        }
    }

    private void buildRow(int base, boolean isStart) {
        WeekTime time = isStart ? draft.start() : draft.end();
        String color = isStart ? "green" : "red";
        String label = isStart ? "Ouverture" : "Fermeture";

        set(base + 1, Items.item(isStart ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
                "<" + color + "><bold>" + label, "<white>" + time.display(),
                isStart ? "<dark_gray>Le serveur ouvre à ce moment." : "<dark_gray>Le serveur ferme à ce moment."));

        set(base + 3, Items.item(Material.SUNFLOWER, "<yellow>Jour : <white>" + WeekTime.dayName(time.day()),
                        "<gray>Clic gauche : jour suivant", "<gray>Clic droit : jour précédent"),
                click -> update(isStart, t -> t.withDay(click.isRightClick() ? t.day().minus(1) : t.day().plus(1))));

        set(base + 4, Items.amount(Items.item(Material.CLOCK, "<yellow>Heure : <white>" + String.format("%02d h", time.hour()),
                        "<gray>Clic gauche : +1 h", "<gray>Clic droit : -1 h", "<gray>Shift + clic : ±6 h"), time.hour()),
                click -> {
                    int step = click.isShiftClick() ? 360 : 60;
                    update(isStart, t -> t.plusMinutesSameDay(click.isRightClick() ? -step : step));
                });

        set(base + 5, Items.amount(Items.item(Material.COMPASS, "<yellow>Minutes : <white>" + String.format("%02d", time.minute()),
                        "<gray>Clic gauche : +5 min", "<gray>Clic droit : -5 min", "<gray>Shift + clic : ±1 min"), time.minute()),
                click -> {
                    int step = click.isShiftClick() ? 1 : 5;
                    update(isStart, t -> t.withTime(t.hour(), Math.floorMod(t.minute() + (click.isRightClick() ? -step : step), 60)));
                });

        set(base + 7, Items.item(Material.NETHER_STAR, "<aqua>Raccourcis",
                        "<gray>Clic gauche : <white>00:00 <dark_gray>(minuit)",
                        "<gray>Clic droit : <white>12:00 <dark_gray>(midi)",
                        "<gray>Shift + clic : <white>18:00"),
                click -> update(isStart, t -> click.isShiftClick() ? t.withTime(18, 0) : t.withTime(click.isRightClick() ? 12 : 0, 0)));
    }

    private void update(boolean isStart, UnaryOperator<WeekTime> change) {
        draft = isStart ? draft.withStart(change.apply(draft.start())) : draft.withEnd(change.apply(draft.end()));
        refresh();
    }

    private void save() {
        if (!draft.isValid()) {
            playError();
            Text.send(viewer, "<prefix><red>L'ouverture et la fermeture ne peuvent pas être identiques.");
            return;
        }
        Schedule schedule = plugin.data().schedule();
        if (index < 0) {
            if (schedule.size() >= Schedule.MAX_WINDOWS) {
                playError();
                Text.send(viewer, "<prefix><red>Nombre maximum de créneaux atteint.");
                return;
            }
            schedule.add(draft);
        } else {
            schedule.set(index, draft);
        }
        plugin.data().save();
        AccessManager access = plugin.access();
        access.scheduleChanged();
        playSuccess();
        Text.send(viewer, "<prefix><green>Créneau enregistré : <white>" + draft.start().display() + "</white> → <white>" + draft.end().display() + "</white>.");
        if (access.mode() == AccessMode.AUTO && access.isUnplannedClosing()) {
            Text.send(viewer, "<prefix><yellow>⚠ On est hors créneau : les joueurs hors whitelist seront déconnectés dans "
                    + plugin.getConfig().getLong("access.unplanned-close-delay", 15) + " secondes.");
        }
        navigate(new ScheduleMenu(plugin, viewer));
    }
}
