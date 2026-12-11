package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.feature.Performance;
import fr.slipers.xsmp.util.Durations;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Performances & RAM (menu vanilla) : état de la mémoire et les leviers pour en consommer moins. */
public final class PerformanceMenu extends Screen {

    private static final String KEY = "performance.";

    public PerformanceMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return "<#ff7a59><bold>Performances & RAM";
    }

    @Override
    protected Screen back() {
        return new CategoryMenu(plugin, viewer, CategoryMenu.Category.SERVER);
    }

    @Override
    protected void build() {
        Performance perf = plugin.performance();
        double tps = Math.min(20, Bukkit.getTPS()[0]);
        double mspt = Bukkit.getAverageTickTime();
        String tpsColor = tps >= 19.5 ? "<green>" : tps >= 17 ? "<gold>" : "<red>";
        int chunks = 0;
        int entities = 0;
        for (World w : Bukkit.getWorlds()) {
            chunks += w.getChunkCount();
            entities += w.getEntityCount();
        }
        text("<gray>RAM : " + perf.usageLabel() + " <dark_gray>• <gray>réservée : <white>" + Performance.gigabytes(Performance.allocatedBytes()),
                "<gray>TPS : " + tpsColor + String.format(Locale.FRANCE, "%.1f", tps) + " <dark_gray>• <gray>MSPT : <white>"
                        + String.format(Locale.FRANCE, "%.1f", mspt) + " ms <dark_gray>• <gray>chunks : <white>" + chunks
                        + " <dark_gray>• <gray>entités : <white>" + entities);
        if (perf.pressureSteps() > 0) {
            text("<gold>⚠ Vue des mondes baissée de " + perf.pressureSteps() * 2 + " chunks (RAM saturée).");
        }

        // ── TPS : mobs par chunk et réglages optimisés ──
        int limit = plugin.chunkLimit().limit();
        List<fr.slipers.xsmp.feature.ChunkLimit.Crowded> top = fr.slipers.xsmp.feature.ChunkLimit.crowded(1);
        List<String> chunkTip = new ArrayList<>(List.of(
                "<gray>Limite de mobs dans un chunk, et les", "<gray>chunks les plus peuplés du serveur.", "",
                "<gray>Limite : " + (limit == 0 ? "<red>aucune" : "<white>" + limit + " mobs")));
        if (!top.isEmpty()) {
            chunkTip.add("<gray>Chunk le plus peuplé : <white>" + top.getFirst().mobs() + " mobs");
        }
        chunkTip.add("");
        chunkTip.add("<yellow>▸ Clic pour ouvrir");
        button(Icon.of(Material.COW_SPAWN_EGG), "<#ff7a59>Mobs par chunk ▸", chunkTip, () -> new ChunkLimitMenu(plugin, viewer).open());
        var tuning = plugin.tuning();
        List<String> tuningTip = new ArrayList<>(List.of(
                "<gray>Options du serveur (Paper, Spigot) qui", "<gray>l'allègent beaucoup, en un clic.", "",
                "<gray>En place : <white>" + tuning.appliedCount() + " / " + fr.slipers.xsmp.feature.ServerTuning.TWEAKS.size()));
        if (tuning.anyPending()) {
            tuningTip.add("<gold>⏳ En attente d'un redémarrage");
        }
        tuningTip.add("");
        tuningTip.add("<yellow>▸ Clic pour ouvrir");
        button(Icon.of(Material.NETHER_STAR), "<#ff7a59>Réglages optimisés ▸", tuningTip, () -> new TuningMenu(plugin, viewer).open());

        // ── Vue des joueurs AFK ──
        configToggle(Icon.of(Material.WHITE_BED), "<white>Vue réduite AFK", KEY + "afk-view.enabled", true, List.of(
                "<gray>Un joueur AFK charge moins de chunks", "<gray>autour de lui (moins de RAM), sa vue", "<gray>revient dès qu'il bouge.",
                "<dark_gray>Joueurs concernés en ce moment : " + perf.reducedPlayers()), null);
        configNumber(Icon.of(Material.SPYGLASS), "<white>Vue AFK", List.of("<gray>Distance de vue des joueurs AFK."),
                KEY + "afk-view.distance", 4, 2, 16, 1, " chunks", null);
        configToggle(Icon.of(Material.HOPPER), "<white>Garder les fermes", KEY + "afk-view.keep-farms", true, List.of(
                "<gray>Ne descend jamais sous la distance de", "<gray>simulation : les fermes AFK tournent", "<gray>comme avant."), null);

        // ── Vue adaptée à la RAM ──
        configToggle(Icon.of(Material.REDSTONE), "<white>Vue selon la RAM", KEY + "adaptive-view.enabled", true, List.of(
                "<gray>Si la RAM sature, la distance de vue", "<gray>des mondes baisse de 2 chunks (puis", "<gray>remonte quand ça va mieux)."), null);
        configNumber(Icon.of(Material.REDSTONE_TORCH), "<white>Seuil de RAM", List.of("<gray>À partir de quelle RAM occupée on", "<gray>baisse la distance de vue."),
                KEY + "adaptive-view.high-percent", 85, 50, 98, 1, " %", null);
        configNumber(Icon.of(Material.COMPASS), "<white>Vue minimum", List.of("<gray>La distance de vue ne descend", "<gray>jamais en dessous."),
                KEY + "adaptive-view.min-distance", 6, 2, 32, 1, " chunks", null);

        // ── Nettoyage du sol ──
        List<String> cleanTip = new ArrayList<>(List.of(
                "<gray>Quand trop d'objets traînent au sol, ils", "<gray>sont supprimés après un compte à rebours",
                "<gray>annoncé (sauf ceux lâchés il y a moins", "<gray>d'une minute et les objets renommés).",
                "", "<gray>Au sol en ce moment : <white>" + Performance.groundEntities()));
        if (perf.lastCleanupAt() > 0) {
            cleanTip.add("<dark_gray>Dernier nettoyage il y a " + Durations.formatLong(Math.max(1, (System.currentTimeMillis() - perf.lastCleanupAt()) / 1000))
                    + " (" + perf.lastCleanupCount() + " supprimés)");
        }
        configToggle(Icon.of(Material.BRUSH), "<white>Nettoyage du sol", KEY + "cleanup.enabled", true, cleanTip, null);
        configNumber(Icon.of(Material.CHEST), "<white>Seuil d'objets", List.of("<gray>Nombre d'objets et d'orbes d'XP au sol", "<gray>qui déclenche le nettoyage."),
                KEY + "cleanup.threshold", 600, 50, 100_000, 50, "", null);
        configNumber(Icon.of(Material.CLOCK), "<white>Vérification", List.of("<gray>Tous les combien on compte", "<gray>les objets au sol."),
                KEY + "cleanup.check-minutes", 5, 1, 120, 1, " min", null);
        button(Icon.of(Material.LAVA_BUCKET), perf.cleanupRunning() ? "<gold>Nettoyage en cours..." : "<#ff7a59>Nettoyer maintenant", List.of(
                "<gray>Lance le compte à rebours (" + perf.cleanupWarning() + " s)", "<gray>puis vide le sol, quel que soit le seuil."), () -> {
            if (perf.startCleanup()) {
                done("Nettoyage lancé : le sol sera vidé dans " + perf.cleanupWarning() + " s.");
            } else {
                fail("Un nettoyage est déjà en cours.");
            }
        });

        // ── Salle d'attente ──
        configToggle(Icon.of(Material.END_STONE), "<white>Salle d'attente", KEY + "unload-waiting-room", true, List.of(
                "<gray>Décharge le monde de la salle d'attente", "<gray>des candidatures quand personne n'y", "<gray>est (il revient tout seul au besoin)."), null);

        // ── Fermes des absents ──
        List<String> pauseTip = new ArrayList<>(List.of(
                "<gray>Sans joueur autour, les chunks se", "<gray>déchargent et leurs fermes s'arrêtent.",
                "<gray>Les « chunk loaders » sont bloqués : un", "<gray>objet, un mob ou un wagonnet ne passe",
                "<gray>plus un portail si aucun joueur n'est", "<gray>près du départ ou de l'arrivée.",
                "", "<gray>Passages refusés : <white>" + perf.blockedLoaders()));
        if (perf.lastBlockedAt() > 0) {
            pauseTip.add("<dark_gray>Dernier il y a " + Durations.formatLong(Math.max(1, (System.currentTimeMillis() - perf.lastBlockedAt()) / 1000))
                    + " en " + perf.lastBlockedWhere());
        }
        configToggle(Icon.of(Material.CRYING_OBSIDIAN), "<white>Pas de fermes pour les absents", KEY + "pause-empty-areas", true, pauseTip, null);
        int forced = perf.forcedChunks();
        if (forced > 0) {
            button(Icon.of(Material.STRUCTURE_VOID), "<#ff7a59>Chunks forcés : " + forced, List.of(
                    "<gray>Gardés chargés en permanence par", "<gray>/forceload : leurs fermes tournent", "<gray>même quand personne n'est là.",
                    "", "<yellow>▸ Clic pour les libérer"), () -> confirm("Libérer les chunks forcés ?", List.of(
                    "<gray>Les <white>" + forced + "</white> chunk(s) gardés par /forceload", "<gray>se déchargeront quand personne n'y est."),
                    "<green>Libérer", () -> {
                        int n = perf.clearForcedChunks();
                        new PerformanceMenu(plugin, viewer).done(n + " chunk(s) libéré(s).");
                    }));
        }

        button(Icon.gui("icon/info"), "<gray>Conseils RAM", List.of(
                "<white>TPS bas mais RAM libre ?",
                "<gray>Plus de RAM n'aide pas : le jeu calcule",
                "<gray>chaque tick sur un seul cœur. Ce qui le",
                "<gray>ralentit, ce sont les mobs entassés et",
                "<gray>les chunks simulés (voir Mobs par chunk",
                "<gray>et Réglages optimisés).",
                "",
                "<white>Pourquoi le panel affiche toujours beaucoup ?",
                "<gray>Java garde la RAM réservée (-Xmx) même",
                "<gray>quand elle est libre : le chiffre du panel",
                "<gray>baisse peu. Ce qui compte, c'est la RAM",
                "<gray>occupée ci-dessus (moins de pauses, pas",
                "<gray>de crash quand ça monte).",
                "",
                "<white>Sur un panel de 8 Go et plus :",
                "<gray>• Xmx = RAM du panel moins 1 à 1,5 Go",
                "<gray>• flags d'Aikar (G1GC) dans la commande",
                "<gray>• view-distance 8 à 10, simulation 6 à 8",
                "<gray>• pré-générer la carte (Chunky)"), this::refresh);
    }
}
