package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.feature.MobCaps;
import fr.slipers.xsmp.feature.VocabQuiz;
import fr.slipers.xsmp.gui.CategoryMenu.Category;
import fr.slipers.xsmp.schedule.AccessMode;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Items;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Panneau principal /xsmp, dans le style de l'ancien panneau : l'état du serveur en haut, puis les six
 * catégories en quinconce avec leurs infos en direct, et le ramassage des objets (réglage perso de l'admin).
 */
public final class MainMenu extends Menu {

    public MainMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected String title() {
        return "<gradient:#ff9a3c:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>• Administration";
    }

    @Override
    protected Menu copy() {
        return new MainMenu(plugin, viewer);
    }

    @Override
    protected void build() {
        AccessManager access = plugin.access();
        boolean open = access.isOpen();
        ApplicationManager apps = plugin.applications();
        int pending = apps.enabled() ? apps.pending().size() : 0;

        // ── État du serveur ──
        List<String> statusLore = new ArrayList<>();
        statusLore.add("");
        statusLore.addAll(access.statusLines());
        statusLore.add("");
        if (pending > 0) {
            statusLore.add("<" + ApplicationManager.PINK + ">✉ " + pending + " candidature" + (pending > 1 ? "s" : "") + " en attente");
        }
        statusLore.add("<dark_gray>Heure du serveur : " + Durations.formatAbsolute(access.now()));
        set(4, Items.glow(Items.item(open ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
                open ? "<green><bold>● SERVEUR OUVERT" : "<red><bold>● SERVEUR FERMÉ", statusLore)));

        // Rangée du haut : 19, 21, 23, 25 — rangée du bas : 29, 31, 33 (en quinconce, comme l'ancien panneau)
        server(19);
        applications(21, pending);
        players(23);
        world(25);
        games(29);
        pickup(31);
        settings(33);

        set(40, Items.item(Material.BARRIER, "<red>Fermer"), click -> closeLater());
    }

    // ───────────────────────────── Catégories ─────────────────────────────

    private void server(int slot) {
        AccessManager access = plugin.access();
        AccessMode mode = access.mode();
        int windows = plugin.data().schedule().windows().size();
        int whitelist = plugin.data().whitelist().entries().size();
        Updater updater = plugin.updater();
        List<String> info = new ArrayList<>();
        info.add(info("Mode d'accès", "<" + mode.color() + ">" + mode.label()));
        info.add(info("Créneaux d'ouverture", "<white>" + windows));
        info.add(info("Whitelist des horaires", "<white>" + whitelist + " joueur" + (whitelist > 1 ? "s" : "")));
        if (plugin.restart().isScheduled()) {
            info.add(info("Redémarrage", "<gold>dans " + Durations.formatLong(plugin.restart().remainingSeconds())));
        }
        info.add(info("Version", "<white>v" + updater.currentVersion()
                + (updater.pendingVersion() != null ? " <green>→ v" + updater.pendingVersion() + " prête" : "")));
        category(slot, 1, false, Category.SERVER, List.of("Horaires, mode d'accès, whitelist,", "rappels, redémarrage, mises à jour."), info);
    }

    private void applications(int slot, int pending) {
        ApplicationManager apps = plugin.applications();
        int questions = apps.questions().size();
        int factions = apps.factions().size();
        List<String> info = new ArrayList<>();
        if (apps.enabled()) {
            info.add(info("État", "<green>● Activées"));
            info.add(info("En attente", pending > 0 ? "<" + ApplicationManager.PINK + "><bold>" + pending : "<white>0"));
        } else {
            info.add(info("État", "<red>● Désactivées"));
        }
        info.add(info("Formulaire", questions == 0 ? "<gold>vide (à créer)" : "<white>" + questions + " question" + (questions > 1 ? "s" : "")));
        info.add(info("Factions", "<white>" + factions));
        category(slot, Math.max(1, pending), pending > 0, Category.APPLICATIONS,
                List.of("Whitelist sélective : les nouveaux joueurs", "candidatent, tu acceptes ou refuses."), info);
    }

    private void players(int slot) {
        int online = Bukkit.getOnlinePlayers().size();
        int enabled = 0;
        java.util.Collection<PlayerCommands.Entry> entries = plugin.commands().entries();
        for (PlayerCommands.Entry e : entries) {
            if (plugin.commands().isEnabled(e)) {
                enabled++;
            }
        }
        List<DeathTracker.Row> top = plugin.deaths().leaderboard();
        List<String> info = new ArrayList<>();
        info.add(info("Connectés", "<white>" + online + " <dark_gray>/ " + Bukkit.getMaxPlayers()));
        info.add(info("Commandes actives", "<white>" + enabled + " <dark_gray>/ " + entries.size()));
        info.add(info("Minorant", top.isEmpty() ? "<dark_gray>personne" : "<#b87dff>" + Text.escape(top.getFirst().name())));
        category(slot, 1, false, Category.PLAYERS, List.of("Commandes des joueurs, morts et", "badge Minorant, TopLuck (anti x-ray)."), info);
    }

    private void world(int slot) {
        int chests = plugin.deathChests().all().size();
        List<String> info = new ArrayList<>();
        info.add(info("Invincibilité", plugin.protection().joinEnabled() ? "<green>" + plugin.protection().joinSeconds() + " s <gray>à la connexion" : "<red>désactivée"));
        info.add(info("Mobs", "<gray>passifs " + MobCaps.coloredPercent(plugin.mobs().percent(MobCaps.Kind.PASSIVE))
                + " <dark_gray>· <gray>agressifs " + MobCaps.coloredPercent(plugin.mobs().percent(MobCaps.Kind.HOSTILE))));
        info.add(info("Coffres de mort", plugin.deathChests().enabled()
                ? "<green>activés <dark_gray>· <white>" + chests + " <gray>en attente" : "<red>désactivés"));
        category(slot, 1, false, Category.WORLD, List.of("Connexion & arrêt, apparition", "des mobs, coffres de mort."), info);
    }

    private void games(int slot) {
        VocabQuiz vocab = plugin.vocab();
        String holder = vocab.tagHolderName();
        List<String> info = new ArrayList<>();
        if (!vocab.enabled()) {
            info.add(info("Vocabulaire", "<red>désactivé"));
        } else if (vocab.running()) {
            info.add(info("Vocabulaire", "<green>question en cours !"));
        } else {
            info.add(info("Vocabulaire", "<green>prochaine dans " + Durations.formatLong(Math.max(60, vocab.secondsUntilNext()))));
        }
        info.add(info("Polyglotte", holder == null ? "<dark_gray>personne" : "<#7fe7ff>" + Text.escape(holder)));
        category(slot, 1, false, Category.GAMES, List.of("Les petits jeux qui animent le chat :", "vocabulaire et tag Polyglotte."), info);
    }

    private void settings(int slot) {
        java.time.LocalTime daily = plugin.restart().dailyTime();
        List<String> info = new ArrayList<>();
        info.add(info("Discord", plugin.discord().isEnabled() ? "<green>● activé"
                : plugin.discord().isConfigured() ? "<red>● désactivé" : "<red>● pas de webhook"));
        info.add(info("Redémarrage de nuit", daily != null ? "<white>" + daily : "<red>désactivé"));
        info.add(info("Mises à jour à chaud", plugin.updater().hotReloadEnabled() ? "<green>activées" : "<red>désactivées"));
        category(slot, 1, false, Category.SETTINGS, List.of("Discord, sauvegardes, chat, tab list,", "logo du serveur, monde figé..."), info);
    }

    /** Réglage perso de l'admin qui ouvre le menu : ramasser ou non les objets au sol (= /xsmp pickup). */
    private void pickup(int slot) {
        boolean on = plugin.pickup().enabled(viewer);
        List<String> lore = new ArrayList<>();
        lore.add("<gray>Réglage perso : quand c'est coupé, tu ne");
        lore.add("<gray>ramasses plus rien au sol (pratique pour");
        lore.add("<gray>inspecter un coffre de mort sans rien prendre).");
        lore.add("");
        lore.add(on ? "<green><bold>✔ ACTIVÉ" : "<gold><bold>✖ COUPÉ");
        lore.add("");
        lore.add("<yellow>▸ Clic pour " + (on ? "couper" : "réactiver"));
        lore.add("<dark_gray>Ou : /xsmp pickup on|off");
        ItemStack item = Items.item(Material.HOPPER, (on ? "<#c8d6e5>" : "<gold>") + "<bold>Ramassage des objets", lore);
        set(slot, on ? item : Items.glow(item), click -> {
            plugin.pickup().set(viewer, !on);
            Text.send(viewer, on ? "<prefix><gold>Ramassage des objets coupé : <gray>tu ne ramasses plus rien au sol."
                    : "<prefix><green>Ramassage des objets activé.");
            refresh();
        });
    }

    // ───────────────────────────── Outils ─────────────────────────────

    private static String info(String label, String value) {
        return "<dark_gray>  • <gray>" + label + " : " + value;
    }

    private void category(int slot, int amount, boolean glow, Category category, List<String> description, List<String> info) {
        List<String> lore = new ArrayList<>();
        description.forEach(line -> lore.add("<gray>" + line));
        lore.add("");
        lore.addAll(info);
        lore.add("");
        lore.add("<yellow>▸ Clic pour ouvrir");
        String name = "<" + category.color() + "><bold>" + category.label();
        // Joueurs : la tête (avec le skin) de l'admin qui ouvre le menu
        ItemStack item = category.icon() == Material.PLAYER_HEAD
                ? Items.head(viewer.getUniqueId(), viewer.getName(), name, lore)
                : Items.item(category.icon(), name, lore);
        item = Items.amount(item, amount);
        set(slot, glow ? Items.glow(item) : item, click -> navigate(new CategoryMenu(plugin, viewer, category)));
    }
}
