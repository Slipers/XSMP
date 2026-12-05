package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.apply.Question;
import fr.slipers.xsmp.apply.RulesConsent;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Le règlement du serveur (/reglement). Quand il a changé, le joueur doit l'accepter pour continuer à jouer : pas de
 * fermeture avec Échap, « J'accepte » après le temps de lecture, « Je refuse » le déconnecte (sans rien perdre).
 */
public final class RulesScreen extends Screen {

    /** Début de lecture, par joueur (le temps de lecture ne repart pas de zéro à chaque réouverture). */
    private static final Map<UUID, Long> READING = new ConcurrentHashMap<>();

    public RulesScreen(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    private RulesConsent consent() {
        return plugin.rules();
    }

    @Override
    protected String title() {
        return consent().isPending(viewer) ? "<#ffd27f><bold>☰ Nouveau règlement" : "<#ffd27f><bold>☰ Règlement du serveur";
    }

    @Override
    protected boolean escapable() {
        return !consent().isPending(viewer);
    }

    @Override
    protected int columns() {
        return 1;
    }

    @Override
    protected int buttonWidth() {
        return 220;
    }

    @Override
    protected void build() {
        RulesConsent consent = consent();
        List<Question> rules = consent.rules();
        boolean pending = consent.isPending(viewer);
        if (rules.isEmpty()) {
            text("<gray>Ce serveur n'a pas de règlement écrit.");
            return;
        }
        if (pending) {
            text("<#ffd27f>Le règlement a changé depuis ta dernière visite.", "<gray>Lis-le en entier puis accepte-le pour continuer à jouer.", "");
        }
        for (Question q : rules) {
            text("<gold><bold>☰ " + Text.escape(q.text()), "");
            List<String> pages = q.pages();
            for (int i = 0; i < pages.size(); i++) {
                if (i > 0) {
                    text("<dark_gray>───────────");
                }
                text(List.of(pages.get(i).replace("\\n", "\n").split("\n", -1)));
            }
            text("");
        }
        if (!pending) {
            if (!consent.mustAccept(viewer)) {
                if (consent.upToDate(viewer)) {
                    text("<green>✔ Tu as accepté ce règlement.");
                }
                return;
            }
            text("<#ffd27f>Ce règlement a changé : <gray>tu l'accepteras à ta", "<gray>prochaine connexion, ou dès maintenant ci-dessous.");
        } else {
            text("<gray>As-tu bien tout lu ?");
        }
        long left = readingLeft();
        if (left > 0) {
            int secs = (int) Math.ceil(left / 1000.0);
            button(Icon.NONE, "<dark_gray>⏳ J'accepte <gray>(dans " + secs + " s)", List.of("<gray>Prends le temps de lire le règlement :",
                    "<gray>le bouton s'active tout seul."), this::refresh);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (showing()) {
                    refresh();
                }
            }, Math.max(1, (left + 49) / 50));
        } else {
            button(Icon.gui("icon/checkmark"), "<green><bold>✔ J'accepte le règlement", () -> {
                if (readingLeft() > 0) {
                    refresh();
                    return;
                }
                READING.remove(viewer.getUniqueId());
                consent.accept(viewer);
                close();
            });
        }
        if (pending) {
            // Le bouton du bas (à la place de « Fermer ») : refuser
            exit("<red>✖ Je refuse", () -> confirm("Refuser le règlement ?", List.of(
                    "<gray>Sans l'accepter, tu ne peux pas jouer :", "<gray>tu seras déconnecté. Tu ne perds rien",
                    "<gray>et tu pourras le relire à ta prochaine connexion."), "<red>Je refuse", () -> {
                READING.remove(viewer.getUniqueId());
                consent.refuse(viewer);
            }));
        }
    }

    @Override
    protected Screen back() {
        return null;
    }

    /** Temps de lecture qu'il reste avant de pouvoir accepter (ms). */
    private long readingLeft() {
        int delay = plugin.applications().rulesDelay();
        if (delay <= 0) {
            return 0;
        }
        long start = READING.computeIfAbsent(viewer.getUniqueId(), k -> System.currentTimeMillis());
        return Math.max(0, start + delay * 1000L - System.currentTimeMillis());
    }
}
