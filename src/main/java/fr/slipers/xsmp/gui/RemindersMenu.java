package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.data.DataStore;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Rappels de fermeture (menu vanilla) : ajouter, modifier, supprimer, compte à rebours final, aperçu. */
public final class RemindersMenu extends Screen {

    public RemindersMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<yellow><bold>Rappels de fermeture";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.SERVER);
    }

    @Override
    protected void build() {
        DataStore data = plugin.data();
        text("<gray>Les joueurs connectés reçoivent un message (et un son)",
                "<gray>à chacun de ces moments avant la fermeture du serveur.");
        List<Integer> reminders = data.reminders();
        if (reminders.isEmpty()) {
            text("<dark_gray>Aucun rappel pour l'instant.");
        }
        for (int value : reminders) {
            button(Icon.of(Material.BELL), "<gold>" + Durations.formatLong(value) + " avant", List.of(
                    "<gray>Message envoyé " + Durations.formatLong(value), "<gray>avant la fermeture.", "", "<yellow>▸ Clic : modifier ou supprimer"),
                    () -> new ReminderScreen(value).open());
        }
        if (reminders.size() < DataStore.MAX_REMINDERS) {
            button(Icon.of(Material.LIME_DYE), "<green>＋ Ajouter un rappel", List.of("<gray>Ex : 10m, 2h, 45s, 1h30."),
                    () -> askText("Nouveau rappel", List.of("<gray>Combien de temps <gold>avant la fermeture</gold> envoyer le rappel ?",
                            "<dark_gray>Ex : 10m, 2h, 45s, 1h30"), "", 16, 1, input -> {
                        long seconds = parse(input);
                        if (seconds <= 0) {
                            return "Délai invalide : entre 1s et 24h (ex : 10m, 2h, 45s).";
                        }
                        List<Integer> list = new ArrayList<>(data.reminders());
                        if (list.contains((int) seconds)) {
                            return "Ce rappel existe déjà.";
                        }
                        list.add((int) seconds);
                        data.setReminders(list);
                        data.save();
                        flash("<green>✔ Rappel ajouté : " + Durations.formatLong(seconds) + " avant.");
                        return null;
                    }));
        }
        int countdown = data.countdown();
        button(Icon.of(Material.TARGET), "<red>Compte à rebours <gray>" + (countdown > 0 ? countdown + " s" : "coupé"), List.of(
                "<gray>Gros chiffres à l'écran pendant les", "<gray>dernières secondes avant la fermeture.", "<dark_gray>0 = désactivé"),
                () -> askNumber("Compte à rebours final", List.of("<gray>Durée des gros chiffres à l'écran (0 = coupé)."),
                        0, DataStore.MAX_COUNTDOWN, 1, countdown, " s", v -> {
                            data.setCountdown(v);
                            data.save();
                        }));
        button(Icon.of(Material.SPYGLASS), "<aqua>Aperçu", List.of("<gray>T'envoie un exemple de rappel et", "<gray>le compte à rebours (rien qu'à toi)."), () -> {
            close();
            preview();
        });
        button(Icon.of(Material.WATER_BUCKET), "<white>Réinitialiser", List.of("<gray>Rappels par défaut : 1 h, 30 min,", "<gray>15 min, 5 min, 1 min, 30 s",
                        "<gray>et un compte à rebours de 5 s."),
                () -> confirm("Réinitialiser les rappels ?", List.of("<gray>Les rappels actuels seront remplacés par ceux par défaut."), "<gold>Réinitialiser", () -> {
                    data.setReminders(DataStore.DEFAULT_REMINDERS);
                    data.setCountdown(DataStore.DEFAULT_COUNTDOWN);
                    data.save();
                    new RemindersMenu(plugin, viewer).done("Rappels réinitialisés.");
                }));
    }

    private static long parse(String input) {
        long seconds = Durations.parse(input == null ? "" : input.strip());
        return seconds <= 0 || seconds > 86400 ? -1 : seconds;
    }

    /** Un rappel : le modifier ou le supprimer. */
    private final class ReminderScreen extends Screen {
        private final int value;

        ReminderScreen(int value) {
            super(RemindersMenu.this.plugin, RemindersMenu.this.viewer);
            this.value = value;
        }

        @Override
        protected String title() {
            return "<yellow><bold>Rappel : " + Durations.formatLong(value) + " avant";
        }

        @Override
        protected Screen back() {
            return new RemindersMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            DataStore data = plugin.data();
            text("<gray>Envoyé " + Durations.formatLong(value) + " avant la fermeture.");
            button(Icon.of(Material.CLOCK), "<white>Changer le délai", () -> askText("Modifier le rappel",
                    List.of("<gray>Nouveau délai <dark_gray>(ex : 10m, 2h, 45s, 1h30)"), Durations.formatLong(value), 16, 1, input -> {
                        long seconds = parse(input);
                        if (seconds <= 0) {
                            return "Délai invalide : entre 1s et 24h (ex : 10m, 2h, 45s).";
                        }
                        List<Integer> list = new ArrayList<>(data.reminders());
                        list.remove(Integer.valueOf(value));
                        if (!list.contains((int) seconds)) {
                            list.add((int) seconds);
                        }
                        data.setReminders(list);
                        data.save();
                        new RemindersMenu(plugin, viewer).done("Rappel modifié : " + Durations.formatLong(seconds) + " avant.");
                        return null;
                    }));
            button(Icon.of(Material.LAVA_BUCKET), "<red>Supprimer", () -> {
                List<Integer> list = new ArrayList<>(data.reminders());
                list.remove(Integer.valueOf(value));
                data.setReminders(list);
                data.save();
                new RemindersMenu(plugin, viewer).done("Rappel « " + Durations.formatLong(value) + " avant » supprimé.");
            });
        }
    }

    private void preview() {
        Text.send(viewer, "<prefix><dark_gray>[Aperçu]");
        viewer.sendMessage(Text.msg("closing-reminder", Text.ph("time", "15 minutes"), Text.ph("reopen", "vendredi à 12:00")));
        viewer.sendMessage(Text.msg("closing-reminder-whitelisted"));
        viewer.playSound(viewer.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.2f);
        int countdown = Math.max(1, plugin.data().countdown());
        for (int i = 0; i < countdown; i++) {
            int seconds = countdown - i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!viewer.isOnline()) {
                    return;
                }
                viewer.showTitle(Title.title(
                        Text.msg("closing-countdown-title", Text.ph("seconds", String.valueOf(seconds))),
                        Text.msg("closing-countdown-subtitle", Text.ph("seconds", String.valueOf(seconds))),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(150))));
                viewer.playSound(viewer.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 0.6f + 0.15f * (countdown - seconds));
            }, 40L + i * 20L);
        }
    }
}
