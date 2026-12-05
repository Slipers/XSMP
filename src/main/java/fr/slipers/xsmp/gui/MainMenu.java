package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.access.AccessManager;
import fr.slipers.xsmp.apply.ApplicationManager;
import fr.slipers.xsmp.command.PlayerCommands;
import fr.slipers.xsmp.feature.DeathTracker;
import fr.slipers.xsmp.feature.MobCaps;
import fr.slipers.xsmp.feature.VocabQuiz;
import fr.slipers.xsmp.gui.CategoryMenu.Category;
import fr.slipers.xsmp.update.Updater;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Panneau principal /xsmp (menu vanilla) : l'état du serveur en haut, puis les catégories sur deux colonnes
 * avec leurs infos en direct au survol, le ramassage des objets (réglage perso de l'admin) et les profils.
 */
public final class MainMenu extends Screen {

    public MainMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<gradient:#ffb347:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>• <white>Administration";
    }

    @Override
    protected void build() {
        AccessManager access = plugin.access();
        boolean open = access.isOpen();
        ApplicationManager apps = plugin.applications();
        int pending = apps.enabled() ? apps.pending().size() : 0;

        // ── État du serveur : le strict nécessaire (le détail est au survol du bouton Serveur) ──
        text((open ? "<green><bold>● Ouvert</bold>" : "<red><bold>● Fermé</bold>") + " <dark_gray>• <gray>" + Bukkit.getOnlinePlayers().size() + "/" + Bukkit.getMaxPlayers()
                + " joueurs <dark_gray>• <gray>RAM " + plugin.performance().usageLabel()
                + (pending > 0 ? " <dark_gray>• <" + ApplicationManager.PINK + ">✉ " + pending : ""));

        server();
        applications(pending);
        players();
        world();
        games();
        settings();
        pickup();
        if (plugin.profiles().allowed(viewer)) {
            button(Icon.of(Material.ARMOR_STAND), "<#7bed9f>Profils d'inventaire", List.of(
                    "<gray>Plusieurs inventaires pour toi : un pour", "<gray>jouer, un pour construire, un pour modérer...",
                    "", "<gray>Profil actif : <white>" + Text.escape(plugin.profiles().activeName(viewer)),
                    "", "<yellow>▸ Clic pour ouvrir"), () -> new ProfilesMenu(plugin, viewer).open());
        }
    }

    // ───────────────────────────── Catégories ─────────────────────────────

    private void server() {
        AccessManager access = plugin.access();
        int windows = plugin.data().schedule().windows().size();
        Updater updater = plugin.updater();
        List<String> info = new ArrayList<>();
        info.add(access.isOpen() ? "<green>● Serveur ouvert" : "<red>● Serveur fermé");
        for (String line : access.statusLines()) {
            info.add("<dark_gray>• " + line);
        }
        info.add(info("Heure du serveur", "<white>" + Durations.formatAbsolute(access.now())));
        info.add(info("Créneaux d'ouverture", "<white>" + windows));
        if (plugin.restart().isScheduled()) {
            info.add(info("Redémarrage", "<gold>dans " + Durations.formatLong(plugin.restart().remainingSeconds())));
        }
        info.add(info("Mémoire", plugin.performance().usageLabel()));
        info.add(info("Version", "<white>v" + updater.currentVersion()
                + (updater.pendingVersion() != null ? " <green>→ v" + updater.pendingVersion() + " prête" : "")));
        category(Category.SERVER, "", List.of("Horaires, mode d'accès, whitelist,", "rappels, redémarrage, performances."), info);
    }

    private void applications(int pending) {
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
        category(Category.APPLICATIONS, pending > 0 ? " <" + ApplicationManager.PINK + ">(" + pending + ")" : "",
                List.of("Whitelist sélective : les nouveaux joueurs", "candidatent, tu acceptes ou refuses."), info);
    }

    private void players() {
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
        category(Category.PLAYERS, "", List.of("Commandes des joueurs, morts et", "badge Minorant, TopLuck (anti x-ray)."), info);
    }

    private void world() {
        int chests = plugin.deathChests().all().size();
        List<String> info = new ArrayList<>();
        info.add(info("Invincibilité", plugin.protection().joinEnabled() ? "<green>" + plugin.protection().joinSeconds() + " s <gray>à la connexion" : "<red>désactivée"));
        info.add(info("Mobs", "<gray>passifs " + MobCaps.coloredPercent(plugin.mobs().percent(MobCaps.Kind.PASSIVE))
                + " <dark_gray>· <gray>agressifs " + MobCaps.coloredPercent(plugin.mobs().percent(MobCaps.Kind.HOSTILE))));
        info.add(info("Coffres de mort", plugin.deathChests().enabled()
                ? "<green>activés <dark_gray>· <white>" + chests + " <gray>en attente" : "<red>désactivés"));
        category(Category.WORLD, "", List.of("Connexion & arrêt, apparition", "des mobs, coffres de mort."), info);
    }

    private void games() {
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
        category(Category.GAMES, "", List.of("Les petits jeux qui animent le chat :", "vocabulaire et tag Polyglotte."), info);
    }

    private void settings() {
        java.time.LocalTime daily = plugin.restart().dailyTime();
        List<String> info = new ArrayList<>();
        info.add(info("Discord", plugin.discord().isEnabled() ? "<green>● activé"
                : plugin.discord().isConfigured() ? "<red>● désactivé" : "<red>● pas de webhook"));
        info.add(info("Redémarrage de nuit", daily != null ? "<white>" + daily : "<red>désactivé"));
        info.add(info("Mises à jour à chaud", plugin.updater().hotReloadEnabled() ? "<green>activées" : "<red>désactivées"));
        category(Category.SETTINGS, "", List.of("Discord, sauvegardes, chat, tab list,", "logo du serveur, monde figé..."), info);
    }

    /** Réglage perso de l'admin qui ouvre le menu : ramasser ou non les objets au sol (= /xsmp pickup). */
    private void pickup() {
        boolean on = plugin.pickup().enabled(viewer);
        toggle(Icon.of(Material.HOPPER), "<#c8d6e5>Ramassage", on, List.of(
                "<gray>Réglage perso : quand c'est coupé, tu ne",
                "<gray>ramasses plus rien au sol (pratique pour",
                "<gray>inspecter un coffre de mort sans rien prendre).",
                "<dark_gray>Ou : /xsmp pickup on|off"), value -> {
            plugin.pickup().set(viewer, value);
            Text.send(viewer, value ? "<prefix><green>Ramassage des objets activé."
                    : "<prefix><gold>Ramassage des objets coupé : <gray>tu ne ramasses plus rien au sol.");
        });
    }

    // ───────────────────────────── Outils ─────────────────────────────

    private static String info(String label, String value) {
        return "<dark_gray>• <gray>" + label + " : " + value;
    }

    private void category(Category category, String badge, List<String> description, List<String> info) {
        List<String> tip = new ArrayList<>();
        tip.add("<" + category.color() + "><bold>" + category.label());
        description.forEach(line -> tip.add("<gray>" + line));
        tip.add("");
        tip.addAll(info);
        tip.add("");
        tip.add("<yellow>▸ Clic pour ouvrir");
        Icon icon = category == Category.PLAYERS ? Icon.head(viewer.getUniqueId()) : category.icon();
        button(icon, "<" + category.color() + ">" + category.label() + badge, tip,
                () -> new CategoryMenu(plugin, viewer, category).open());
    }
}
