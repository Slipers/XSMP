package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.data.DataStore;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Rappels de fermeture : ajouter / modifier / supprimer, compte à rebours final, aperçu.
 */
public final class RemindersMenu extends Menu {

    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};

    public RemindersMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return "<dark_gray>Rappels de fermeture";
    }

    @Override
    protected void build() {
        DataStore data = plugin.data();
        set(4, Items.item(Material.BOOK, "<yellow><bold>Rappels de fermeture",
                "<gray>Les joueurs connectés reçoivent un message",
                "<gray>dans le chat (+ un son) à chacun de ces",
                "<gray>moments avant la fermeture du serveur."));

        List<Integer> reminders = data.reminders();
        for (int i = 0; i < reminders.size() && i < SLOTS.length; i++) {
            int value = reminders.get(i);
            set(SLOTS[i], Items.item(Material.BELL, "<gold><bold>" + Durations.formatLong(value) + " avant",
                    "<gray>Message envoyé " + Durations.formatLong(value),
                    "<gray>avant la fermeture.",
                    "",
                    "<yellow>▸ Clic gauche : modifier",
                    "<red>▸ Clic droit : supprimer"), click -> {
                if (click.isRightClick()) {
                    List<Integer> list = new ArrayList<>(data.reminders());
                    list.remove(Integer.valueOf(value));
                    data.setReminders(list);
                    data.save();
                    Text.send(viewer, "<prefix><gray>Rappel « " + Durations.formatLong(value) + " avant » supprimé.");
                    refresh();
                } else {
                    plugin.prompts().ask(viewer,
                            "<white>Nouveau délai pour le rappel <gold>" + Durations.formatLong(value) + "</gold> <gray>(ex : 10m, 2h, 45s, 1h30)</gray> :",
                            input -> {
                                long seconds = parseReminder(input);
                                if (seconds > 0) {
                                    List<Integer> list = new ArrayList<>(data.reminders());
                                    list.remove(Integer.valueOf(value));
                                    list.add((int) seconds);
                                    data.setReminders(list);
                                    data.save();
                                    Text.send(viewer, "<prefix><green>Rappel modifié : <white>" + Durations.formatLong(seconds) + " avant</white>.");
                                }
                                new RemindersMenu(plugin, viewer).open();
                            },
                            () -> new RemindersMenu(plugin, viewer).open());
                }
            });
        }
        if (reminders.isEmpty()) {
            set(13, Items.item(Material.STRUCTURE_VOID, "<gray>Aucun rappel", "<gray>Ajoute-en un avec le bouton vert."));
        }

        set(36, Items.item(Material.ARROW, "<gray>◀ Retour"), click -> navigate(new CategoryMenu(plugin, viewer, CategoryMenu.Category.SERVER)));

        int countdown = data.countdown();
        set(38, Items.amount(Items.item(Material.TARGET, "<red><bold>Compte à rebours final : <white>" + (countdown > 0 ? countdown + " s" : "désactivé"),
                "<gray>Gros chiffres à l'écran pendant les",
                "<gray>dernières secondes avant la fermeture.",
                "",
                "<yellow>▸ Clic gauche : +1 s",
                "<yellow>▸ Clic droit : -1 s",
                "<dark_gray>0 = désactivé, " + DataStore.MAX_COUNTDOWN + " max"), countdown), click -> {
            data.setCountdown(countdown + (click.isRightClick() ? -1 : 1));
            data.save();
            refresh();
        });

        if (reminders.size() < DataStore.MAX_REMINDERS) {
            set(40, Items.item(Material.LIME_DYE, "<green><bold>+ Ajouter un rappel",
                            "<gray>Tape le délai dans le chat", "<gray>(ex : 10m, 2h, 45s, 1h30).", "", "<yellow>▸ Clic pour ajouter"),
                    click -> plugin.prompts().ask(viewer,
                            "<white>Combien de temps <gold>avant la fermeture</gold> envoyer le rappel ? <gray>(ex : 10m, 2h, 45s, 1h30)</gray>",
                            input -> {
                                long seconds = parseReminder(input);
                                if (seconds > 0) {
                                    List<Integer> list = new ArrayList<>(data.reminders());
                                    if (list.contains((int) seconds)) {
                                        Text.send(viewer, "<prefix><yellow>Ce rappel existe déjà.");
                                    } else {
                                        list.add((int) seconds);
                                        data.setReminders(list);
                                        data.save();
                                        Text.send(viewer, "<prefix><green>Rappel ajouté : <white>" + Durations.formatLong(seconds) + " avant</white>.");
                                    }
                                }
                                new RemindersMenu(plugin, viewer).open();
                            },
                            () -> new RemindersMenu(plugin, viewer).open()));
        } else {
            set(40, Items.item(Material.GRAY_DYE, "<gray>Nombre maximum de rappels atteint"));
        }

        set(42, Items.item(Material.SPYGLASS, "<aqua><bold>Aperçu",
                "<gray>T'envoie un exemple de rappel et",
                "<gray>le compte à rebours (rien qu'à toi).", "", "<yellow>▸ Clic pour tester"), click -> {
            closeLater();
            preview();
        });

        set(44, Items.item(Material.WATER_BUCKET, "<white><bold>Réinitialiser",
                "<gray>Remet les rappels par défaut :",
                "<white>1 h, 30 min, 15 min, 5 min, 1 min, 30 s",
                "<gray>et un compte à rebours de 5 s.", "", "<red>▸ Shift + clic pour confirmer"), click -> {
            if (!click.isShiftClick()) {
                playError();
                return;
            }
            data.setReminders(DataStore.DEFAULT_REMINDERS);
            data.setCountdown(DataStore.DEFAULT_COUNTDOWN);
            data.save();
            Text.send(viewer, "<prefix><green>Rappels réinitialisés.");
            refresh();
        });
    }

    private long parseReminder(String input) {
        long seconds = Durations.parse(input);
        if (seconds <= 0 || seconds > 86400) {
            playError();
            Text.send(viewer, "<prefix><red>Délai invalide : <white>" + Text.escape(input) + "</white> <gray>(entre 1s et 24h, ex : 10m, 2h, 45s)");
            return -1;
        }
        return seconds;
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
