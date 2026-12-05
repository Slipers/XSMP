package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.util.Text;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.logging.Level;

/**
 * Menu « vanilla » façon Donut SMP : un écran de dialogue du jeu (titre, texte, champs à remplir et boutons
 * avec icônes sur deux colonnes) au lieu d'un coffre. Les clics reviennent au serveur sous la forme
 * {@code xsmp:m/<écran>/<bouton>} : seul le dernier écran ouvert par un joueur est gardé en mémoire.
 */
public abstract class Screen {

    static final String NAMESPACE = "xsmp";
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicInteger IDS = new AtomicInteger();

    /** Ce qu'un bouton fait ; {@code view} contient les valeurs des champs de l'écran. */
    @FunctionalInterface
    public interface Action {
        void run(DialogResponseView view);
    }

    private record Session(int id, Screen screen, List<Action> actions) {
    }

    protected final XSMPPlugin plugin;
    protected final Player viewer;

    private final List<DialogBody> body = new ArrayList<>();
    private final List<String> lines = new ArrayList<>();
    private final List<DialogInput> inputs = new ArrayList<>();
    private final List<ActionButton> buttons = new ArrayList<>();
    private final List<Action> actions = new ArrayList<>();
    private ActionButton exitButton;
    private int building;
    private String flash;

    protected Screen(XSMPPlugin plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    /** Titre en haut de l'écran (MiniMessage). */
    protected abstract String title();

    /** Remplit l'écran : {@link #text}, {@link #item}, champs, puis {@link #button}. Rappelé à chaque {@link #refresh()}. */
    protected abstract void build();

    /** Écran ouvert par « ◀ Retour » (et par Échap) ; null = un bouton « Fermer ». */
    protected Screen back() {
        return null;
    }

    protected int columns() {
        return 2;
    }

    protected int buttonWidth() {
        return 150;
    }

    protected int textWidth() {
        return 310;
    }

    /** Échap ferme-t-il l'écran (en lançant le bouton du bas) ? Faux = seuls les boutons le ferment. */
    protected boolean escapable() {
        return true;
    }

    // ───────────────────────────── Ouverture ─────────────────────────────

    public final void open() {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(plugin, this::open);
            return;
        }
        if (!viewer.isOnline()) {
            return;
        }
        body.clear();
        lines.clear();
        inputs.clear();
        buttons.clear();
        actions.clear();
        exitButton = null;
        building = IDS.incrementAndGet();
        if (flash != null) {
            text(flash, "");
            flash = null;
        }
        try {
            build();
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Menu " + getClass().getSimpleName() + " : erreur à l'affichage", e);
            text("<red>Une erreur est survenue en affichant ce menu (voir la console).");
        }
        flushText();
        if (exitButton == null) {
            Screen back = back();
            exitButton = back != null
                    ? makeButton(Icon.NONE, "<gray>◀ Retour", List.of(), v -> back.open(), buttonWidth())
                    : makeButton(Icon.NONE, "<red>✖ Fermer", List.of(), v -> close(), buttonWidth());
        }
        DialogBase base = DialogBase.builder(Text.mm(title()))
                .canCloseWithEscape(escapable())
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .body(List.copyOf(body))
                .inputs(List.copyOf(inputs))
                .build();
        DialogType type = buttons.isEmpty()
                ? DialogType.notice(exitButton)
                : DialogType.multiAction(List.copyOf(buttons)).columns(Math.max(1, columns())).exitAction(exitButton).build();
        Dialog dialog = Dialog.create(factory -> factory.empty().base(base).type(type));
        SESSIONS.put(viewer.getUniqueId(), new Session(building, this, List.copyOf(actions)));
        viewer.showDialog(dialog);
    }

    /** Réaffiche l'écran avec des infos à jour. */
    protected final void refresh() {
        open();
    }

    /** Message affiché une fois en haut de l'écran au prochain affichage (ex. : une erreur). */
    protected final void flash(String mm) {
        this.flash = mm;
    }

    /** Affiche une erreur en haut de l'écran et le réaffiche. */
    protected final void fail(String message) {
        playError();
        flash("<red>✖ " + Text.escape(message));
        refresh();
    }

    /** Affiche un message de réussite en haut de l'écran et le réaffiche. */
    protected final void done(String mm) {
        playSuccess();
        flash("<green>✔ " + mm);
        refresh();
    }

    /** Cet écran est-il celui affiché en ce moment au joueur ? */
    protected final boolean showing() {
        Session s = SESSIONS.get(viewer.getUniqueId());
        return s != null && s.screen() == this && viewer.isOnline();
    }

    /** Ferme l'écran. */
    protected final void close() {
        SESSIONS.remove(viewer.getUniqueId());
        viewer.closeDialog();
    }

    /**
     * À appeler avant d'ouvrir autre chose qu'un menu (coffre, livre...) depuis un bouton : l'écran n'est
     * alors pas refermé derrière.
     */
    protected final void detach() {
        SESSIONS.remove(viewer.getUniqueId());
    }

    // ───────────────────────────── Contenu ─────────────────────────────

    /** Lignes de texte (MiniMessage) sous le titre. */
    protected final void text(String... more) {
        lines.addAll(Arrays.asList(more));
    }

    protected final void text(List<String> more) {
        lines.addAll(more);
    }

    /** Un objet dessiné en grand, avec sa description à droite. */
    protected final void item(ItemStack stack, String... description) {
        flushText();
        var builder = DialogBody.item(stack).showDecorations(true).showTooltip(true);
        if (description.length > 0) {
            builder.description(DialogBody.plainMessage(join(Arrays.asList(description)), Math.max(50, textWidth() - 30)));
        }
        body.add(builder.build());
    }

    private void flushText() {
        if (!lines.isEmpty()) {
            body.add(DialogBody.plainMessage(join(lines), textWidth()));
            lines.clear();
        }
    }

    /** Champ de texte ; sa valeur se lit avec {@code view.getText(key)}. */
    protected final void textInput(String key, String label, String initial, int maxLength, int lines) {
        var b = DialogInput.text(key, Text.mm(label)).width(textWidth()).initial(initial == null ? "" : initial)
                .maxLength(Math.max(1, maxLength));
        if (lines > 1) {
            b.multiline(TextDialogInput.MultilineOptions.create(lines, Math.min(512, 12 + lines * 10)));
        }
        inputs.add(b.build());
    }

    /** Case à cocher ; {@code view.getBoolean(key)}. */
    protected final void boolInput(String key, String label, boolean initial) {
        inputs.add(DialogInput.bool(key, Text.mm(label)).initial(initial).build());
    }

    /** Curseur ; {@code view.getFloat(key)}. {@code format} : « %s » = libellé, « %s » = valeur. */
    protected final void sliderInput(String key, String label, int min, int max, int step, int initial, String format) {
        inputs.add(DialogInput.numberRange(key, Text.mm(label), min, max)
                .width(textWidth())
                .step((float) Math.max(1, step))
                .initial((float) Math.max(min, Math.min(max, initial)))
                .labelFormat(format == null ? "%s : %s" : format)
                .build());
    }

    /** Liste de choix ; {@code view.getText(key)} rend l'identifiant choisi. Options : {id, libellé MiniMessage}. */
    protected final void choiceInput(String key, String label, List<String[]> options, String selected) {
        List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
        for (String[] o : options) {
            entries.add(SingleOptionDialogInput.OptionEntry.create(o[0], Text.mm(o[1]), o[0].equals(selected)));
        }
        inputs.add(DialogInput.singleOption(key, Text.mm(label), entries).width(textWidth()).build());
    }

    // ───────────────────────────── Boutons ─────────────────────────────

    protected final void button(Icon icon, String label, List<String> tooltip, Action action) {
        buttons.add(makeButton(icon, label, tooltip, action, buttonWidth()));
    }

    protected final void button(Icon icon, String label, List<String> tooltip, Runnable action) {
        button(icon, label, tooltip, v -> action.run());
    }

    protected final void button(Icon icon, String label, Runnable action) {
        button(icon, label, List.of(), v -> action.run());
    }

    /** Bouton qui lit les champs de l'écran (texte, cases, curseurs). */
    protected final void submit(Icon icon, String label, Action action) {
        button(icon, label, List.of(), action);
    }

    /** Bouton plus large que les autres (ex. : une action importante seule sur sa ligne). */
    protected final void wideButton(Icon icon, String label, List<String> tooltip, Runnable action) {
        buttons.add(makeButton(icon, label, tooltip, v -> action.run(), buttonWidth() * columns() + 10 * (columns() - 1)));
    }

    /** Remplace le bouton du bas (« Retour » / « Fermer ») ; il sert aussi quand on appuie sur Échap. */
    protected final void exit(String label, Runnable action) {
        exitButton = makeButton(Icon.NONE, label, List.of(), v -> action.run(), buttonWidth());
    }

    private ActionButton makeButton(Icon icon, String label, List<String> tooltip, Action action, int width) {
        int index = actions.size();
        actions.add(action);
        Component text = icon == null || icon.isEmpty() ? Text.mm(label)
                : Component.text().append(icon.component()).append(Component.space()).append(Text.mm(label)).build();
        Component tip = tooltip == null || tooltip.isEmpty() ? null : join(tooltip);
        return ActionButton.builder(text)
                .tooltip(tip)
                .width(Math.max(1, Math.min(1024, width)))
                .action(DialogAction.customClick(Key.key(NAMESPACE, "m/" + building + "/" + index), null))
                .build();
    }

    // ───────────────────────────── Outils communs ─────────────────────────────

    /** Interrupteur : libellé avec ✔ / ✖, clic = inverse puis réaffiche. */
    protected final void toggle(Icon icon, String name, boolean on, List<String> description, Consumer<Boolean> set) {
        List<String> tip = new ArrayList<>(description);
        if (!tip.isEmpty()) {
            tip.add("");
        }
        tip.add(on ? "<green>● Activé" : "<red>● Désactivé");
        tip.add("<yellow>▸ Clic pour " + (on ? "désactiver" : "activer"));
        button(icon, name + (on ? " <green>✔" : " <red>✖"), tip, () -> {
            set.accept(!on);
            refresh();
        });
    }

    /** Interrupteur lié à une option booléenne de config.yml. */
    protected final void configToggle(Icon icon, String name, String key, boolean def, List<String> description, Runnable after) {
        toggle(icon, name, plugin.getConfig().getBoolean(key, def), description, value -> {
            saveConfig(key, value);
            if (after != null) {
                after.run();
            }
        });
    }

    /** Réglage chiffré de config.yml : un clic ouvre un curseur. */
    protected final void configNumber(Icon icon, String name, List<String> description, String key, int def, int min, int max,
                                      int step, String unit, Runnable after) {
        int value = Math.max(min, Math.min(max, plugin.getConfig().getInt(key, def)));
        List<String> tip = new ArrayList<>(description);
        if (!tip.isEmpty()) {
            tip.add("");
        }
        tip.add("<gray>Valeur : <white>" + value + unit);
        tip.add("<yellow>▸ Clic pour modifier <dark_gray>(" + min + " à " + max + ")");
        button(icon, name + " <gray>" + value + unit, tip, () -> askNumber(name, description, min, max, step, value, unit, v -> {
            saveConfig(key, v);
            if (after != null) {
                after.run();
            }
        }));
    }

    /** Texte de config.yml modifié dans un champ (MiniMessage accepté). */
    protected final void configText(Icon icon, String name, List<String> description, String key, String current, int maxLength) {
        List<String> tip = new ArrayList<>(description);
        if (!tip.isEmpty()) {
            tip.add("");
        }
        tip.add("<gray>Actuel :");
        for (String line : current.split("\\R|\\\\n|<br>|<newline>")) {
            for (String part : fr.slipers.xsmp.apply.ApplicationManager.wrap(line, 42)) {
                tip.add("<white>" + part);
            }
        }
        tip.add("");
        tip.add("<yellow>▸ Clic pour modifier <dark_gray>(couleurs MiniMessage acceptées)");
        String initial = current.replace("\n", "\\n");
        button(icon, name, tip, () -> askText(name, description, initial, maxLength, maxLength > 120 ? 4 : 1, input -> {
            String value = input.strip();
            if (value.isEmpty()) {
                return "Le texte ne peut pas être vide.";
            }
            saveConfig(key, value);
            Text.send(viewer, "<prefix><green>Texte enregistré.");
            return null;
        }));
    }

    /**
     * Demande un texte dans un petit écran. {@code check} rend un message d'erreur (l'écran est alors réaffiché)
     * ou null quand c'est bon ; on revient ensuite sur cet écran, sauf si {@code check} en a ouvert un autre.
     */
    protected final void askText(String title, List<String> question, String initial, int maxLength, int lines, Function<String, String> check) {
        new TextAsk(this, title, question, initial, maxLength, lines, check, null).open();
    }

    /** Demande un nombre (curseur, ou champ si l'intervalle est très grand). */
    protected final void askNumber(String title, List<String> question, int min, int max, int step, int current, String unit, IntConsumer onValue) {
        new NumberAsk(this, title, question, min, max, step, current, unit, onValue).open();
    }

    /** Demande une confirmation (Oui / Annuler). */
    protected final void confirm(String title, List<String> question, String yes, Runnable onYes) {
        new ConfirmAsk(this, title, question, yes, onYes).open();
    }

    /** Boutons « Page précédente / suivante » d'une liste. */
    protected final void pager(int page, int pages, IntConsumer go) {
        if (page > 0) {
            button(Icon.item("arrow"), "<gray>◀ Page " + page, () -> go.accept(page - 1));
        }
        if (page < pages - 1) {
            button(Icon.item("arrow"), "<gray>Page " + (page + 2) + " ▶", () -> go.accept(page + 1));
        }
    }

    /** Nombre de pages pour {@code size} éléments affichés {@code perPage} par page. */
    protected static int pages(int size, int perPage) {
        return Math.max(1, (size + perPage - 1) / perPage);
    }

    protected static <T> List<T> slice(List<T> all, int page, int perPage) {
        int from = Math.min(all.size(), Math.max(0, page) * perPage);
        return all.subList(from, Math.min(all.size(), from + perPage));
    }

    protected final void saveConfig(String key, Object value) {
        plugin.getConfig().set(key, value);
        plugin.saveConfig();
    }

    protected final void playError() {
        viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
    }

    protected final void playSuccess() {
        viewer.playSound(viewer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.2f);
    }

    private static Component join(List<String> mm) {
        List<Component> parts = new ArrayList<>(mm.size());
        for (String line : mm) {
            parts.add(Text.mm(line));
        }
        return Component.join(JoinConfiguration.newlines(), parts);
    }

    private static int current(Player p) {
        Session s = SESSIONS.get(p.getUniqueId());
        return s == null ? -1 : s.id();
    }

    // ───────────────────────────── Clics ─────────────────────────────

    /** Un bouton a été cliqué ({@code xsmp:m/<écran>/<bouton>}). Thread principal. */
    static void dispatch(Player player, int screenId, int index, DialogResponseView view) {
        Session s = SESSIONS.get(player.getUniqueId());
        if (s == null) {
            // Écran d'avant un rechargement du plugin : on le referme simplement
            player.closeDialog();
            return;
        }
        if (s.id() != screenId || index < 0 || index >= s.actions().size()) {
            s.screen().open();
            return;
        }
        try {
            s.actions().get(index).run(view);
        } catch (RuntimeException e) {
            s.screen().plugin.getLogger().log(Level.WARNING, "Menu " + s.screen().getClass().getSimpleName() + " : erreur sur un bouton", e);
            Text.send(player, "<prefix><red>Erreur dans le menu (voir la console).");
        }
        // Rien d'autre ne s'est ouvert : on referme l'écran (il reste affiché tant que le serveur ne répond pas),
        // sauf si le bouton a ouvert un coffre / inventaire, qui remplace déjà l'écran
        if (SESSIONS.get(player.getUniqueId()) == s) {
            SESSIONS.remove(player.getUniqueId());
            if (player.getOpenInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
                player.closeDialog();
            }
        }
    }

    static void forget(UUID uuid) {
        SESSIONS.remove(uuid);
    }

    /** À l'arrêt du plugin : referme les menus ouverts. */
    public static void closeAll() {
        for (UUID id : SESSIONS.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.closeDialog();
            }
        }
        SESSIONS.clear();
    }

    /** Referme le menu XSMP ouvert par ce joueur (s'il y en a un). */
    public static void closeFor(Player p) {
        if (SESSIONS.remove(p.getUniqueId()) != null) {
            p.closeDialog();
        }
    }

    /** Le joueur a-t-il un menu XSMP ouvert ? */
    public static boolean hasOpen(Player p) {
        return SESSIONS.containsKey(p.getUniqueId());
    }

    // ───────────────────────────── Petits écrans de saisie ─────────────────────────────

    private static final class TextAsk extends Screen {
        private final Screen parent;
        private final String title;
        private final List<String> question;
        private final String value;
        private final int maxLength;
        private final int lines;
        private final Function<String, String> check;
        private final String error;

        TextAsk(Screen parent, String title, List<String> question, String value, int maxLength, int lines,
                Function<String, String> check, String error) {
            super(parent.plugin, parent.viewer);
            this.parent = parent;
            this.title = title;
            this.question = question;
            this.value = value;
            this.maxLength = maxLength;
            this.lines = lines;
            this.check = check;
            this.error = error;
        }

        @Override
        protected String title() {
            return title;
        }

        @Override
        protected Screen back() {
            return parent;
        }

        @Override
        protected void build() {
            text(question);
            if (error != null) {
                text("", "<red>✖ " + error);
            }
            textInput("v", "<gray>Ta réponse", value, maxLength, lines);
            submit(Icon.gui("icon/checkmark"), "<green>Valider", view -> {
                String input = view == null ? null : view.getText("v");
                input = input == null ? "" : input;
                int before = current(viewer);
                String problem = check.apply(input);
                if (problem != null) {
                    playError();
                    new TextAsk(parent, title, question, input, maxLength, lines, check, problem).open();
                } else if (current(viewer) == before) {
                    parent.open();
                }
            });
            exit("<gray>Annuler", parent::open);
        }
    }

    private static final class NumberAsk extends Screen {
        private final Screen parent;
        private final String title;
        private final List<String> question;
        private final int min;
        private final int max;
        private final int step;
        private final int value;
        private final String unit;
        private final IntConsumer onValue;
        private final String error;

        NumberAsk(Screen parent, String title, List<String> question, int min, int max, int step, int value, String unit, IntConsumer onValue) {
            this(parent, title, question, min, max, step, value, unit, onValue, null);
        }

        NumberAsk(Screen parent, String title, List<String> question, int min, int max, int step, int value, String unit,
                  IntConsumer onValue, String error) {
            super(parent.plugin, parent.viewer);
            this.parent = parent;
            this.title = title;
            this.question = question;
            this.min = min;
            this.max = max;
            this.step = Math.max(1, step);
            this.value = Math.max(min, Math.min(max, value));
            this.unit = unit == null ? "" : unit;
            this.onValue = onValue;
            this.error = error;
        }

        /** Au-delà de 400 crans, un curseur est trop imprécis : on écrit la valeur. */
        private boolean typed() {
            return (long) (max - min) / step > 400;
        }

        @Override
        protected String title() {
            return title;
        }

        @Override
        protected Screen back() {
            return parent;
        }

        @Override
        protected void build() {
            text(question);
            text("<dark_gray>De " + min + " à " + max + unit.replace("%", "%%").replace("%%", "%"));
            if (error != null) {
                text("", "<red>✖ " + error);
            }
            if (typed()) {
                textInput("v", "<gray>Valeur", String.valueOf(value), 12, 1);
            } else {
                String shownUnit = unit.replace("%", "%%");
                sliderInput("v", "<gray>Valeur", min, max, step, value, "%s : %s" + shownUnit);
            }
            submit(Icon.gui("icon/checkmark"), "<green>Valider", view -> {
                int v;
                if (typed()) {
                    String raw = view == null ? null : view.getText("v");
                    try {
                        v = Integer.parseInt(raw == null ? "" : raw.strip().replaceAll("[\\s_]", ""));
                    } catch (NumberFormatException e) {
                        playError();
                        new NumberAsk(parent, title, question, min, max, step, value, unit, onValue, "Écris un nombre entier.").open();
                        return;
                    }
                    if (v < min || v > max) {
                        playError();
                        new NumberAsk(parent, title, question, min, max, step, value, unit, onValue,
                                "La valeur doit être entre " + min + " et " + max + ".").open();
                        return;
                    }
                } else {
                    Float f = view == null ? null : view.getFloat("v");
                    v = f == null ? value : Math.max(min, Math.min(max, Math.round(f)));
                }
                int before = current(viewer);
                onValue.accept(v);
                if (current(viewer) == before) {
                    parent.open();
                }
            });
            exit("<gray>Annuler", parent::open);
        }
    }

    private static final class ConfirmAsk extends Screen {
        private final Screen parent;
        private final String title;
        private final List<String> question;
        private final String yes;
        private final Runnable onYes;

        ConfirmAsk(Screen parent, String title, List<String> question, String yes, Runnable onYes) {
            super(parent.plugin, parent.viewer);
            this.parent = parent;
            this.title = title;
            this.question = question;
            this.yes = yes;
            this.onYes = onYes;
        }

        @Override
        protected String title() {
            return title;
        }

        @Override
        protected Screen back() {
            return parent;
        }

        @Override
        protected void build() {
            text(question);
            button(Icon.gui("icon/checkmark"), yes, () -> {
                int before = current(viewer);
                onYes.run();
                if (current(viewer) == before) {
                    parent.open();
                }
            });
            button(Icon.item("barrier"), "<gray>Annuler", parent::open);
            exit("<gray>◀ Retour", parent::open);
        }
    }
}
