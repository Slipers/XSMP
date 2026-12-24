package fr.slipers.xsmp.feature;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.BossBars;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Mini-jeu de vocabulaire : toutes les X minutes, le chat donne quelques mots en français (tirés de
 * vocabulaire.yml) et le premier joueur qui envoie toutes les traductions anglaises gagne un peu d'XP et le tag
 * Polyglotte (jusqu'à ce que quelqu'un d'autre gagne). Les réponses sont cachées aux autres joueurs.
 */
public final class VocabQuiz implements Listener {

    public static final String FILE = "vocabulaire.yml";
    /** Liste spéciale : mélange de toutes les listes. */
    public static final String ALL = "*";
    private static final String COLOR = "#7fe7ff";
    private static final String WORD = "#ffe08a";

    public record WordList(String id, String name, List<String> words) {
    }

    public record Row(UUID uuid, String name, int wins, long bestMillis) {
    }

    private static final class Score {
        String name;
        int wins;
        long bestMillis;
    }

    /** Une question en cours. Les réponses arrivent depuis le chat (asynchrone) : accès sous synchronized. */
    private static final class Round {
        final List<Vocab.Prompt> prompts;
        final String listName;
        final long startNanos = System.nanoTime();
        final long startMillis = System.currentTimeMillis();
        final long endsAt;
        final Map<UUID, boolean[]> progress = new HashMap<>();
        final Map<UUID, String> names = new HashMap<>();
        boolean over;

        Round(List<Vocab.Prompt> prompts, String listName, long endsAt) {
            this.prompts = prompts;
            this.listName = listName;
            this.endsAt = endsAt;
        }
    }

    private final XSMPPlugin plugin;
    private final File listsFile;
    private final File scoresFile;
    private final Map<String, WordList> lists = new LinkedHashMap<>();
    private final Map<UUID, Score> scores = new HashMap<>();
    private final Deque<String> recent = new ArrayDeque<>();
    private final Random random = new Random();
    private volatile Round round;
    private volatile UUID tagHolder;
    private long nextAt;
    private boolean warnedEmpty;
    private BukkitTask task;
    private BossBar bar;

    public VocabQuiz(XSMPPlugin plugin) {
        this.plugin = plugin;
        this.listsFile = new File(plugin.getDataFolder(), FILE);
        this.scoresFile = new File(plugin.getDataFolder(), "vocab-scores.yml");
    }

    // ───────────────────────────── Réglages (config.yml, section vocab) ─────────────────────────────

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    private int clamp(String key, int def, int min, int max) {
        return Math.max(min, Math.min(max, cfg().getInt(key, def)));
    }

    public boolean enabled() {
        return cfg().getBoolean("vocab.enabled", true);
    }

    public int intervalMinutes() {
        return clamp("vocab.interval-minutes", 5, 1, 1440);
    }

    public int wordCount() {
        return clamp("vocab.words", 3, 1, 10);
    }

    public int answerSeconds() {
        return clamp("vocab.answer-seconds", 60, 10, 600);
    }

    public int minPlayers() {
        return clamp("vocab.min-players", 1, 1, 100);
    }

    public int typos() {
        return clamp("vocab.typos", 0, 0, 2);
    }

    public int maxAnswerWords() {
        return clamp("vocab.max-answer-words", 4, 0, 20);
    }

    public boolean hint() {
        return cfg().getBoolean("vocab.hint", false);
    }

    public boolean bossBar() {
        return cfg().getBoolean("vocab.bossbar", true);
    }

    public int rewardXp() {
        return clamp("vocab.reward.xp", 30, 0, 10000);
    }

    public boolean tagEnabled() {
        return cfg().getBoolean("vocab.reward.tag", true);
    }

    public String tagText() {
        return cfg().getString("vocab.reward.tag-text", "<" + COLOR + ">✎ Polyglotte</" + COLOR + ">");
    }

    /** Liste active ("*" = toutes), ou null s'il n'y a aucune liste. */
    public String activeListId() {
        String id = cfg().getString("vocab.list", "meteo");
        if (ALL.equals(id) || lists.containsKey(id)) {
            return id;
        }
        return lists.isEmpty() ? null : lists.keySet().iterator().next();
    }

    public String activeListName() {
        String id = activeListId();
        if (id == null) {
            return "aucune liste";
        }
        return ALL.equals(id) ? "Toutes les listes" : lists.get(id).name();
    }

    public void setActiveList(String id) {
        cfg().set("vocab.list", id);
        plugin.saveConfig();
        recent.clear();
    }

    /** Après un changement de délai : la prochaine question part du délai complet à partir de maintenant. */
    public void rescheduled() {
        nextAt = System.currentTimeMillis() + intervalMinutes() * 60_000L;
    }

    // ───────────────────────────── Listes de mots (vocabulaire.yml) ─────────────────────────────

    public void load() {
        if (!listsFile.exists()) {
            plugin.saveResource(FILE, false);
        }
        lists.clear();
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(listsFile);
        ConfigurationSection section = yml.getConfigurationSection("lists");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                lists.put(id, new WordList(id, section.getString(id + ".name", id), new ArrayList<>(section.getStringList(id + ".words"))));
            }
        }
        recent.clear();
        warnedEmpty = false;
        loadScores();
    }

    private void saveLists() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(listsFile);
        yml.set("lists", null);
        for (WordList list : lists.values()) {
            yml.set("lists." + list.id() + ".name", list.name());
            yml.set("lists." + list.id() + ".words", list.words());
        }
        try {
            yml.save(listsFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer " + FILE + " : " + e.getMessage());
        }
    }

    public List<WordList> lists() {
        return List.copyOf(lists.values());
    }

    public WordList list(String id) {
        return lists.get(id);
    }

    /** Lignes valables d'une liste ("*" = toutes les listes). */
    public List<Vocab.Entry> entries(String id) {
        List<Vocab.Entry> entries = new ArrayList<>();
        for (WordList list : lists.values()) {
            if (ALL.equals(id) || list.id().equals(id)) {
                for (String line : list.words()) {
                    Vocab.Entry e = Vocab.parse(line);
                    if (e != null) {
                        entries.add(e);
                    }
                }
            }
        }
        return entries;
    }

    /** Questions possibles avec une liste (mots français regroupés, réponses trop longues retirées). */
    public List<Vocab.Prompt> prompts(String id) {
        return id == null ? List.of() : Vocab.prompts(entries(id), maxAnswerWords());
    }

    /** Crée une liste vide et renvoie son identifiant. */
    public String createList(String name) {
        String base = slug(name);
        String id = base;
        for (int i = 2; lists.containsKey(id) || ALL.equals(id); i++) {
            id = base + "-" + i;
        }
        lists.put(id, new WordList(id, name.trim(), new ArrayList<>()));
        saveLists();
        return id;
    }

    public void renameList(String id, String name) {
        WordList list = lists.get(id);
        if (list != null) {
            lists.put(id, new WordList(id, name.trim(), list.words()));
            saveLists();
        }
    }

    public void deleteList(String id) {
        if (lists.remove(id) != null) {
            saveLists();
        }
    }

    /** Ajoute "anglais = français" ; renvoie un message d'erreur, ou null si c'est fait. */
    public String addWord(String id, String line) {
        WordList list = lists.get(id);
        if (list == null) {
            return "Cette liste n'existe plus.";
        }
        Vocab.Entry entry = Vocab.parse(line);
        if (entry == null) {
            return "Écris le mot comme ceci : anglais = français (ex : a rainbow = un arc-en-ciel).";
        }
        String clean = entry.english() + " = " + entry.french();
        for (String existing : list.words()) {
            Vocab.Entry e = Vocab.parse(existing);
            if (e != null && Vocab.normalize(e.english()).equals(Vocab.normalize(entry.english()))
                    && Vocab.frenchKey(e.french()).equals(Vocab.frenchKey(entry.french()))) {
                return "Ce mot est déjà dans la liste.";
            }
        }
        list.words().add(clean);
        saveLists();
        return null;
    }

    /** Retire les lignes dont le mot anglais ou français correspond ; renvoie le nombre de lignes retirées. */
    public int removeWord(String id, String query) {
        WordList list = lists.get(id);
        if (list == null || query.isBlank()) {
            return 0;
        }
        String en = Vocab.normalize(query);
        String fr = Vocab.frenchKey(query);
        Vocab.Entry asLine = Vocab.parse(query);
        int before = list.words().size();
        list.words().removeIf(line -> {
            Vocab.Entry e = Vocab.parse(line);
            if (e == null) {
                return line.trim().equalsIgnoreCase(query.trim());
            }
            if (asLine != null) {
                return Vocab.normalize(e.english()).equals(Vocab.normalize(asLine.english()))
                        && Vocab.frenchKey(e.french()).equals(Vocab.frenchKey(asLine.french()));
            }
            return Vocab.normalize(e.english()).equals(en) || Vocab.frenchKey(e.french()).equals(fr);
        });
        int removed = before - list.words().size();
        if (removed > 0) {
            saveLists();
        }
        return removed;
    }

    public void removeLine(String id, int index) {
        WordList list = lists.get(id);
        if (list != null && index >= 0 && index < list.words().size()) {
            list.words().remove(index);
            saveLists();
        }
    }

    static String slug(String name) {
        String s = Normalizer.normalize(name.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (s.length() > 24) {
            s = s.substring(0, 24).replaceAll("-+$", "");
        }
        return s.isEmpty() ? "liste" : s;
    }

    // ───────────────────────────── Scores et tag Polyglotte (vocab-scores.yml) ─────────────────────────────

    private void loadScores() {
        scores.clear();
        tagHolder = null;
        if (!scoresFile.exists()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(scoresFile);
        ConfigurationSection players = yml.getConfigurationSection("players");
        if (players != null) {
            for (String key : players.getKeys(false)) {
                UUID id = uuid(key);
                if (id == null) {
                    continue;
                }
                Score s = new Score();
                s.name = players.getString(key + ".name", "?");
                s.wins = players.getInt(key + ".wins");
                s.bestMillis = players.getLong(key + ".best-ms");
                scores.put(id, s);
            }
        }
        tagHolder = recordHolder();
    }

    private void saveScores() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("tag-holder", tagHolder == null ? null : tagHolder.toString());
        for (Map.Entry<UUID, Score> e : scores.entrySet()) {
            String key = "players." + e.getKey();
            yml.set(key + ".name", e.getValue().name);
            yml.set(key + ".wins", e.getValue().wins);
            yml.set(key + ".best-ms", e.getValue().bestMillis);
        }
        try {
            yml.save(scoresFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Impossible d'enregistrer vocab-scores.yml : " + e.getMessage());
        }
    }

    private static UUID uuid(String s) {
        try {
            return s == null ? null : UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Classement : victoires, puis meilleur temps. */
    public List<Row> leaderboard() {
        List<Row> rows = new ArrayList<>();
        scores.forEach((id, s) -> rows.add(new Row(id, s.name, s.wins, s.bestMillis)));
        rows.sort(Comparator.comparingInt(Row::wins).reversed().thenComparingLong(r -> r.bestMillis() <= 0 ? Long.MAX_VALUE : r.bestMillis()));
        return rows;
    }

    /** Joueur qui a le meilleur temps de tous les temps (porte le tag Polyglotte), ou null. */
    private UUID recordHolder() {
        UUID best = null;
        long bestMs = 0;
        for (Map.Entry<UUID, Score> e : scores.entrySet()) {
            long ms = e.getValue().bestMillis;
            if (ms > 0 && (best == null || ms < bestMs)) {
                best = e.getKey();
                bestMs = ms;
            }
        }
        return best;
    }

    public UUID tagHolder() {
        return tagHolder;
    }

    public String tagHolderName() {
        UUID id = tagHolder;
        if (id == null) {
            return null;
        }
        Score s = scores.get(id);
        return s != null ? s.name : Bukkit.getOfflinePlayer(id).getName();
    }

    /** Tag affiché après le pseudo de ce joueur, ou null (utilisable depuis le chat asynchrone). */
    public Component tagFor(UUID uuid) {
        UUID holder = tagHolder;
        if (holder == null || !holder.equals(uuid) || !tagEnabled()) {
            return null;
        }
        return Text.mm(tagText());
    }

    /** Remet le classement (et donc le tag) à zéro. */
    public void reset() {
        UUID old = tagHolder;
        tagHolder = null;
        scores.clear();
        saveScores();
        refreshRank(old);
    }

    private void refreshRank(UUID uuid) {
        Player p = uuid == null ? null : Bukkit.getPlayer(uuid);
        if (p != null) {
            plugin.ranks().refresh(p);
        }
    }

    // ───────────────────────────── Déroulement ─────────────────────────────

    public void start() {
        rescheduled();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        round = null;
        hideBar();
        saveScores();
    }

    public boolean running() {
        return round != null;
    }

    /** Secondes avant la prochaine question (0 si une question est en cours). */
    public long secondsUntilNext() {
        return round != null ? 0 : Math.max(0, (nextAt - System.currentTimeMillis()) / 1000);
    }

    /** Joueurs qui peuvent jouer : connectés, pas en vanish, pas AFK. */
    private int activePlayers() {
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!plugin.vanish().isVanished(p) && !plugin.afk().isAfk(p.getUniqueId()) && !candidate(p)) {
                n++;
            }
        }
        return n;
    }

    private void tick() {
        long now = System.currentTimeMillis();
        Round r = round;
        if (r != null) {
            if (now >= r.endsAt) {
                timeout(r);
            } else {
                updateBar(r, now);
            }
            return;
        }
        if (!enabled() || now < nextAt) {
            return;
        }
        rescheduled();
        if (activePlayers() < minPlayers()) {
            return;
        }
        String error = ask();
        if (error != null && !warnedEmpty) {
            warnedEmpty = true;
            plugin.getLogger().warning("Jeu de vocabulaire : " + error);
        }
    }

    /** Pose une question maintenant ; renvoie un message d'erreur, ou null. */
    public String ask() {
        if (round != null) {
            return "Une question est déjà en cours.";
        }
        String listId = activeListId();
        if (listId == null) {
            return "Aucune liste de mots dans " + FILE + ".";
        }
        List<Vocab.Prompt> pool = prompts(listId);
        if (pool.isEmpty()) {
            return "La liste « " + activeListName() + " » n'a aucun mot utilisable.";
        }
        List<Vocab.Prompt> chosen = Vocab.draw(pool, wordCount(), recent, random);
        int keep = Math.min(40, pool.size() / 2);
        for (Vocab.Prompt p : chosen) {
            recent.addLast(Vocab.key(p));
        }
        while (recent.size() > keep) {
            recent.removeFirst();
        }
        Round r = new Round(chosen, activeListName(), System.currentTimeMillis() + answerSeconds() * 1000L);
        round = r;
        warnedEmpty = false;
        for (Player p : Text.audience()) {
            if (!plugin.settings().get(p, PlayerSettings.Setting.VOCAB)) {
                continue;
            }
            sendQuestion(p, r);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.4f);
        }
        Bukkit.getConsoleSender().sendMessage(Text.mm("<" + COLOR + ">✎ Vocabulaire</" + COLOR + "> <gray>: " + Text.escape(reveal(r, false))));
        if (bossBar()) {
            bar = BossBar.bossBar(barTitle(r, answerSeconds()), 1f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!candidate(p) && plugin.settings().get(p, PlayerSettings.Setting.VOCAB)) {
                    BossBars.show(p, bar);
                }
            }
        }
        return null;
    }

    private String words(int n) {
        return n == 1 ? "le mot" : "les " + n + " mots";
    }

    private String rewardText() {
        int xp = rewardXp();
        String tag = "le tag <tag>";
        if (xp > 0 && tagEnabled()) {
            return "<white>" + xp + " XP</white> et " + tag;
        }
        if (xp > 0) {
            return "<white>" + xp + " XP</white>";
        }
        return tagEnabled() ? tag : "la gloire";
    }

    /** Joueur en salle d'attente des candidatures : il ne voit pas le jeu. */
    private boolean candidate(Player p) {
        return plugin.applications() != null && plugin.applications().isWaiting(p);
    }

    private void sendQuestion(Player p, Round r) {
        if (candidate(p)) {
            return;
        }
        int n = r.prompts.size();
        long left = Math.max(1, (r.endsAt - System.currentTimeMillis() + 999) / 1000);
        List<String> lines = new ArrayList<>();
        lines.add("");
        lines.add("<" + COLOR + "><bold>✎ VOCABULAIRE</bold></" + COLOR + "> <dark_gray>·</dark_gray> <gray>" + Text.escape(r.listName));
        lines.add("<white>Traduis en <aqua>anglais</aqua> " + (n == 1 ? "ce mot" : "ces " + n + " mots") + " :");
        for (int i = 0; i < n; i++) {
            Vocab.Prompt prompt = r.prompts.get(i);
            lines.add("  <dark_gray>" + (i + 1) + ".</dark_gray> <" + WORD + ">" + Text.escape(prompt.french()) + "</" + WORD + ">"
                    + (hint() ? " <dark_gray>(" + Text.escape(prompt.hint()) + ")" : ""));
        }
        lines.add("<gray>Le plus rapide gagne " + rewardText() + "<gray> ! <dark_gray>(" + left + " s)");
        lines.add("<dark_gray>Réponds dans le chat" + (n > 1 ? ", ex : <gray>" + example(n) + "</gray>" : "")
                + ". Tes réponses ne sont vues que par toi.");
        lines.add("");
        for (String line : lines) {
            p.sendMessage(Text.mm(line, Placeholder.parsed("tag", tagText())));
        }
    }

    private static String example(int n) {
        List<String> words = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            words.add("mot" + i);
        }
        return String.join(", ", words);
    }

    private Component barTitle(Round r, long secondsLeft) {
        List<String> words = new ArrayList<>();
        for (Vocab.Prompt p : r.prompts) {
            words.add("<" + WORD + ">" + Text.escape(p.french()) + "</" + WORD + ">");
        }
        return Text.mm("<" + COLOR + ">✎</" + COLOR + "> <white>En anglais :</white> " + String.join(" <dark_gray>·</dark_gray> ", words)
                + " <gray>— " + secondsLeft + " s");
    }

    private void updateBar(Round r, long now) {
        if (bar == null) {
            return;
        }
        long total = Math.max(1, r.endsAt - r.startMillis);
        long left = Math.max(0, r.endsAt - now);
        bar.progress(Math.max(0f, Math.min(1f, (float) left / total)));
        bar.name(barTitle(r, (left + 999) / 1000));
    }

    private void hideBar() {
        if (bar != null) {
            BossBars.hideEverywhere(bar);
            bar = null;
        }
    }

    /** "le Soleil → the Sun · la comète → a comet". */
    private String reveal(Round r, boolean colored) {
        List<String> parts = new ArrayList<>();
        for (Vocab.Prompt p : r.prompts) {
            parts.add(colored
                    ? "<" + WORD + ">" + Text.escape(p.french()) + "</" + WORD + "> <dark_gray>→</dark_gray> <white>" + Text.escape(p.shownAnswers()) + "</white>"
                    : p.french() + " → " + p.shownAnswers());
        }
        return String.join(colored ? " <dark_gray>·</dark_gray> " : " · ", parts);
    }

    private void broadcast(String line) {
        Component c = Text.mm(line, Placeholder.parsed("tag", tagText()));
        plugin.settings().broadcast(c, PlayerSettings.Setting.VOCAB);
    }

    private void endRound(Round r) {
        if (round == r) {
            round = null;
        }
        hideBar();
        rescheduled();
    }

    private void timeout(Round r) {
        String closest = null;
        int best = 0;
        synchronized (r) {
            if (r.over) {
                return;
            }
            r.over = true;
            for (Map.Entry<UUID, boolean[]> e : r.progress.entrySet()) {
                int count = count(e.getValue());
                if (count > best) {
                    best = count;
                    closest = r.names.get(e.getKey());
                }
            }
        }
        endRound(r);
        int n = r.prompts.size();
        broadcast("<" + COLOR + ">✎</" + COLOR + "> <gray>Temps écoulé ! Personne n'a trouvé " + words(n) + "."
                + (closest != null ? " <dark_gray>(le plus proche : <white>" + Text.escape(closest) + "</white>, " + best + "/" + n + ")" : ""));
        broadcast("<dark_gray>  Réponses : " + reveal(r, true));
    }

    /** Annule la question en cours (admin) ; false s'il n'y en a pas. */
    public boolean cancel() {
        Round r = round;
        if (r == null) {
            return false;
        }
        synchronized (r) {
            if (r.over) {
                return false;
            }
            r.over = true;
        }
        endRound(r);
        broadcast("<" + COLOR + ">✎</" + COLOR + "> <gray>Question de vocabulaire annulée. <dark_gray>Réponses : " + reveal(r, true));
        return true;
    }

    private static int count(boolean[] got) {
        int n = 0;
        for (boolean b : got) {
            if (b) {
                n++;
            }
        }
        return n;
    }

    private void win(Round r, Player player, long elapsedNanos) {
        endRound(r);
        int n = r.prompts.size();
        long ms = Math.max(1, elapsedNanos / 1_000_000);
        UUID id = player.getUniqueId();
        long serverBest = 0;
        for (Score s : scores.values()) {
            if (s.bestMillis > 0 && (serverBest == 0 || s.bestMillis < serverBest)) {
                serverBest = s.bestMillis;
            }
        }
        Score score = scores.computeIfAbsent(id, k -> new Score());
        score.name = player.getName();
        score.wins++;
        boolean personal = score.bestMillis <= 0 || ms < score.bestMillis;
        boolean record = serverBest > 0 && ms < serverBest;
        if (personal) {
            score.bestMillis = ms;
        }
        String time = seconds(ms);
        String extra = record ? " <" + WORD + "><bold>Record du serveur !</bold></" + WORD + ">"
                : personal && score.wins > 1 ? " <gray>(record perso)" : "";

        // Le tag va au détenteur du record absolu (meilleur temps de tous les temps)
        UUID previous = tagHolder;
        tagHolder = recordHolder();
        boolean newHolder = tagEnabled() && id.equals(tagHolder) && !id.equals(previous);
        broadcast("<" + COLOR + ">✎</" + COLOR + "> <gold><bold>★ " + Text.escape(player.getName()) + "</bold></gold> <white>a trouvé " + words(n)
                + " en <gold><bold>" + time + "</bold></gold> !" + extra);
        broadcast("<dark_gray>  Réponses : " + reveal(r, true));
        if (newHolder) {
            String before = previous == null ? null : scores.containsKey(previous) ? scores.get(previous).name : Bukkit.getOfflinePlayer(previous).getName();
            broadcast("<dark_gray>  » <gray>" + Text.escape(player.getName()) + " porte maintenant le tag <tag><gray>"
                    + " avec le meilleur temps du serveur" + (before != null ? " (repris à " + Text.escape(before) + ")" : "") + ".");
        }
        int xp = rewardXp();
        if (xp > 0 && (plugin.dungeons() == null || !plugin.dungeons().hold(player, xp))) {
            player.giveExp(xp);
        }
        Text.send(player, "<" + COLOR + ">✎</" + COLOR + "> <green>Bravo !</green> <gray>" + (xp > 0 ? "+" + xp + " XP · " : "")
                + score.wins + " victoire" + (score.wins > 1 ? "s" : "") + " · record " + seconds(score.bestMillis));
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p != player && plugin.settings().get(p, PlayerSettings.Setting.VOCAB)) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.5f, 1.6f);
            }
        }
        saveScores();
        if (newHolder) {
            refreshRank(previous);
            plugin.ranks().refresh(player);
        }
    }

    /** "8,4 s". */
    public static String seconds(long millis) {
        return String.format(Locale.FRANCE, "%.1f s", millis / 1000.0);
    }

    // ───────────────────────────── Réponses (chat) ─────────────────────────────

    /** Avant la mise en forme du chat (HIGH). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Round r = round;
        if (r == null) {
            return;
        }
        Player player = event.getPlayer();
        if (plugin.vanish().isVanished(player) || candidate(player)) {
            return;
        }
        Vocab.Attempt attempt = Vocab.attempt(Text.plain(event.message()), r.prompts, typos());
        if (attempt == null) {
            return;
        }
        // Le message contient au moins une bonne réponse : personne d'autre ne le voit
        event.setCancelled(true);
        int n = r.prompts.size();
        String reply;
        boolean won = false;
        boolean progress = false;
        long elapsed = 0;
        synchronized (r) {
            if (r.over) {
                reply = "<gray>Trop tard, la question est terminée !";
            } else if (attempt.guesses() > n + 3) {
                reply = "<red>✖ Trop de mots d'un coup</red> <gray>: envoie seulement tes " + (n == 1 ? "réponse" : n + " réponses")
                        + ". <dark_gray>(Ton message contenait une réponse : il n'a pas été envoyé aux autres.)";
            } else {
                boolean[] got = r.progress.computeIfAbsent(player.getUniqueId(), k -> new boolean[n]);
                r.names.put(player.getUniqueId(), player.getName());
                for (int idx : attempt.found()) {
                    progress |= !got[idx];
                    got[idx] = true;
                }
                int count = count(got);
                if (count == n) {
                    r.over = true;
                    won = true;
                    elapsed = System.nanoTime() - r.startNanos;
                }
                List<String> parts = new ArrayList<>();
                for (int i = 0; i < attempt.found().size(); i++) {
                    parts.add("<green>✔ " + Text.escape(attempt.right().get(i)) + "</green> <dark_gray>("
                            + Text.escape(r.prompts.get(attempt.found().get(i)).french()) + ")</dark_gray>");
                }
                for (String w : attempt.wrong()) {
                    parts.add("<red>✖ " + Text.escape(w) + "</red>");
                }
                List<String> missing = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    if (!got[i]) {
                        missing.add(r.prompts.get(i).french());
                    }
                }
                reply = String.join(" <dark_gray>·</dark_gray> ", parts) + " <gray>— <white>" + count + "/" + n + "</white>"
                        + (missing.isEmpty() ? "" : " <dark_gray>(reste : " + Text.escape(String.join(", ", missing)) + ")");
            }
        }
        String message = "<" + COLOR + ">✎</" + COLOR + "> " + reply;
        boolean finished = won;
        boolean good = progress;
        long time = elapsed;
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            Text.send(player, message);
            if (!finished) {
                player.playSound(player.getLocation(), good ? Sound.ENTITY_EXPERIENCE_ORB_PICKUP : Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, good ? 1.5f : 0.8f);
            } else {
                win(r, player, time);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Round r = round;
            if (r != null && player.isOnline() && plugin.settings().get(player, PlayerSettings.Setting.VOCAB)) {
                sendQuestion(player, r);
                if (bar != null && !candidate(player)) {
                    BossBars.show(player, bar);
                }
            }
        }, 40L);
    }

    // ───────────────────────────── /vocab ─────────────────────────────

    /** /vocab : question en cours (et ta progression) ou temps avant la prochaine, tes victoires. */
    public void info(CommandSender sender) {
        Round r = round;
        if (r != null && sender instanceof Player p) {
            sendQuestion(p, r);
            boolean[] got;
            synchronized (r) {
                boolean[] g = r.progress.get(p.getUniqueId());
                got = g == null ? null : g.clone();
            }
            if (got != null) {
                Text.send(p, "<" + COLOR + ">✎</" + COLOR + "> <gray>Tu en as déjà trouvé <white>" + count(got) + "/" + r.prompts.size() + "</white>.");
            }
        } else if (r != null) {
            Text.send(sender, "<prefix><gray>Question en cours : " + Text.escape(reveal(r, false)));
        } else if (enabled()) {
            Text.send(sender, "<prefix><gray>Prochaine question de vocabulaire dans <white>" + Durations.formatLong(Math.max(1, secondsUntilNext()))
                    + "</white> <dark_gray>(" + wordCount() + " mot" + (wordCount() > 1 ? "s" : "") + ", liste « " + Text.escape(activeListName()) + " »)");
        } else {
            Text.send(sender, "<prefix><gray>Le jeu de vocabulaire est désactivé.");
        }
        if (sender instanceof Player p) {
            Score s = scores.get(p.getUniqueId());
            String holder = tagHolderName();
            Text.send(p, "<dark_gray>  » <gray>Tes victoires : <white>" + (s == null ? 0 : s.wins) + "</white>"
                    + (s != null && s.bestMillis > 0 ? " <dark_gray>·</dark_gray> ton record : <white>" + seconds(s.bestMillis) + "</white>" : "")
                    + (tagEnabled() && holder != null ? " <dark_gray>·</dark_gray> tag <tag><gray> : <white>" + Text.escape(holder) : ""),
                    Placeholder.parsed("tag", tagText()));
        }
    }

    /** /vocab top. */
    public void top(CommandSender sender) {
        List<Row> rows = leaderboard();
        Text.send(sender, "<" + COLOR + "><bold>✎ Classement du vocabulaire</bold></" + COLOR + ">");
        if (rows.isEmpty()) {
            Text.send(sender, "<dark_gray>  Personne n'a encore gagné.");
            return;
        }
        UUID holder = tagHolder;
        for (int i = 0; i < Math.min(10, rows.size()); i++) {
            Row row = rows.get(i);
            Text.send(sender, "<dark_gray>  " + (i + 1) + ". <white>" + Text.escape(row.name()) + " <gray>— " + row.wins() + " victoire" + (row.wins() > 1 ? "s" : "")
                    + (row.bestMillis() > 0 ? " <dark_gray>· record " + seconds(row.bestMillis()) : "")
                    + (row.uuid().equals(holder) && tagEnabled() ? " <tag>" : ""), Placeholder.parsed("tag", tagText()));
        }
    }
}
