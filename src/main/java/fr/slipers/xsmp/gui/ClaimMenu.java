package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.claim.ClaimManager;
import fr.slipers.xsmp.claim.CompassPassage;
import fr.slipers.xsmp.claim.GeometerCompass;
import fr.slipers.xsmp.claim.Ritual;
import fr.slipers.xsmp.claim.RitualTiers;
import fr.slipers.xsmp.util.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** /claim : son territoire (faction ou perso), le suivi de sa demande, sa sélection au compas et le rituel de l'Étoile. */
public final class ClaimMenu extends Screen {

    static final String GREEN = "<#7bed9f>";
    static final String GOLD = "<#ffd27f>";
    static final String BLUE = "<#7fb2ff>";

    public ClaimMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    /** L'avancement d'une demande, dans sa couleur. */
    static String stage(ClaimManager.Request r) {
        return "<" + r.review().stage().color() + ">" + r.review().stage().label() + "</" + r.review().stage().color() + ">";
    }

    @Override
    protected String title() {
        return "<gradient:#7bed9f:#7fe7ff><bold>⚑ Territoire</bold></gradient>";
    }

    /** Icône du compas (texture du pack si le pack est actif). */
    static Icon compassIcon(XSMPPlugin plugin) {
        if (!plugin.pack().isEnabled()) {
            return Icon.of(Material.CLOCK);
        }
        return Icon.custom(Component.object(ObjectContents.sprite(Key.key("minecraft", "items"),
                Key.key(GeometerCompass.MODEL.getNamespace(), "item/" + GeometerCompass.MODEL.getKey()))));
    }

    static String ago(long at) {
        long minutes = Math.max(0, (System.currentTimeMillis() - at) / 60_000);
        if (minutes < 1) {
            return "à l'instant";
        }
        if (minutes < 60) {
            return "il y a " + minutes + " min";
        }
        long hours = minutes / 60;
        return hours < 48 ? "il y a " + hours + " h" : "il y a " + hours / 24 + " jours";
    }

    static String chunkList(List<Long> chunks, int max) {
        List<String> parts = new ArrayList<>();
        for (long c : chunks) {
            if (parts.size() == max) {
                parts.add("…");
                break;
            }
            parts.add(ClaimManager.chunkX(c) + ", " + ClaimManager.chunkZ(c));
        }
        return "<white>" + String.join("</white> <dark_gray>•</dark_gray> <white>", parts) + "</white>";
    }

    @Override
    protected void build() {
        ClaimManager claims = plugin.claims();
        Ritual ritual = plugin.ritual();
        UUID id = viewer.getUniqueId();
        String owner = claims.ownerOf(viewer);
        boolean personal = ClaimManager.isPersonal(owner);
        int size = claims.size(owner);
        int credits = claims.credits(owner);
        text((personal ? "<gray>Territoire perso " : "") + claims.ownerTag(owner) + " <dark_gray>• <white>" + size + "</white> <gray>chunk" + Text.s(size) + " <dark_gray>• <white>"
                + credits + "</white> <gray>crédit" + Text.s(credits));
        Location l = viewer.getLocation();
        int cx = l.getBlockX() >> 4;
        int cz = l.getBlockZ() >> 4;
        String here = claims.ownerId(l);
        text("<gray>Ici : chunk <white>" + cx + ", " + cz + "</white> <dark_gray>• " + (ritual.altarChunk(l.getWorld().getName(), cx, cz)
                ? GOLD + "terre de l'autel" : here == null ? "<gray>zone libre" : claims.ownerTag(here)));
        List<ClaimManager.Request> pending = claims.requestsOf(owner);
        ClaimManager.Decision last = claims.lastDecision(owner);
        if (!pending.isEmpty()) {
            ClaimManager.Request r = pending.getFirst();
            int unread = r.review().unreadByPlayer();
            text(GOLD + "⌛ Demande en cours</#ffd27f> <gray>: <white>" + r.size() + "</white> chunk" + Text.s(r.size()) + ", envoyée par <white>" + Text.escape(r.byName())
                    + "</white> " + ago(r.at()), "<gray>État : " + stage(r) + (unread > 0 ? " <dark_gray>• " + BLUE + "✉ " + unread + (unread > 1 ? " messages d'un admin" : " message d'un admin") : ""));
        } else if (last != null) {
            text(last.accepted() ? GREEN + "✔ Dernière demande acceptée</#7bed9f> <gray>(" + last.chunks() + " chunk" + Text.s(last.chunks()) + ", " + ago(last.at()) + ")"
                    : "<red>✖ Dernière demande refusée</red>" + (last.reason() == null ? "" : " <gray>: <white>" + Text.escape(last.reason()))
                    + " <dark_gray>(" + ago(last.at()) + ")");
        }
        boolean surveyor = claims.isSurveyor(id, owner);
        if (!surveyor && size == 0) {
            text("", "<gray>Pour obtenir un territoire, accomplis le " + GOLD + "rituel de l'Étoile</#ffd27f> <gray>à l'autel intact"
                    + (ritual.placed() ? " <dark_gray>(ta boussole pointe vers lui)" : " <dark_gray>(pas encore là)") + "<gray>.");
        }

        if (surveyor) {
            ClaimManager.Selection sel = claims.selection(id);
            int n = sel == null ? 0 : sel.size();
            button(compassIcon(plugin), GOLD + "✦ Ma sélection <gray>(" + n + ")", List.of("<gray>Les chunks choisis au compas,",
                    "<gray>à envoyer aux admins.", "", "<yellow>▸ Clic pour ouvrir", "<dark_gray>Ou : compas en main, accroupi + clic droit"),
                    () -> new SelectionScreen(plugin, viewer).open());
        }
        if (!pending.isEmpty()) {
            ClaimManager.Request r = pending.getFirst();
            button(Icon.of(r.ritual() ? Material.NETHER_STAR : Material.PAPER), "<white>Suivre ma demande", List.of(
                    "<gray>" + r.size() + " chunk" + Text.s(r.size()) + " • " + stage(r), "", "<yellow>▸ Clic pour voir"), () -> new PendingScreen(plugin, viewer).open());
            int unread = r.review().unreadByPlayer();
            button(Icon.of(Material.WRITABLE_BOOK), (unread > 0 ? BLUE + "<bold>✉ Discussion</bold> <white>(" + unread + " nouveau" + (unread > 1 ? "x" : "") + ")"
                    : "<white>✉ Discussion avec les admins"), List.of("<gray>Écrire aux admins à propos", "<gray>de la demande."), () -> new Discussion(plugin, viewer, "").open());
        }
        button(Icon.of(Material.LODESTONE), GOLD + "Le rituel de l'Étoile", List.of("<gray>Où est l'autel, comment faire,", "<gray>le Traité de l'Arpenteur.",
                "", "<yellow>▸ Clic pour ouvrir"), () -> new RitualScreen(plugin, viewer).open());
        if (claims.enabled()) {
            RitualTiers.Offering next = ritual.offering(owner);
            button(Icon.of(next.item()), GOLD + "Paliers du rituel <gray>(" + Ritual.stageLabel(next) + ")", List.of(
                    "<gray>Prochaine offrande : <white>" + Text.escape(next.label()), "<gray>+" + next.credits() + " crédit" + Text.s(next.credits()) + " de territoire.", "",
                    "<yellow>▸ Clic pour voir tous les paliers"),
                    () -> new RitualTiersMenu(plugin, viewer, owner, new ClaimMenu(plugin, viewer), false).open());
        }
        if (surveyor && !personal && ritual.passage() != null) {
            long wait = ritual.passage().cooldownLeft(owner);
            button(compassIcon(plugin), GOLD + "Passer le compas", List.of("<gray>Transmettre ton Compas du Géomètre", "<gray>à un autre membre, à l'autel.",
                    wait > 0 ? "<dark_gray>Possible dans " + CompassPassage.duration(wait) + "." : "", "<yellow>▸ Clic pour ouvrir"),
                    () -> new CompassPassageMenu(plugin, viewer).open());
        }
        if (ritual.passage() != null && ritual.passage().offerFor(id) != null) {
            CompassPassage.Offer o = ritual.passage().offerFor(id);
            button(compassIcon(plugin), GREEN + "<bold>✦ Compas proposé", List.of("<white>" + Text.escape(o.giverName()) + " <gray>veut te transmettre",
                    "<gray>son compas (" + o.secondsLeft() + " s).", "", "<yellow>▸ Clic pour répondre"), () -> CompassPassageMenu.offer(plugin, viewer));
        }
        button(Icon.of(Material.SPYGLASS), "<white>Voir les bords du chunk", List.of("<gray>Pendant 10 s : <green>vert</green> <gray>= ton territoire,",
                "<red>rouge</red> <gray>= un autre, <white>blanc</white> <gray>= libre."), () -> {
            close();
            claims.showBorders(viewer);
        });
    }

    // ───────────────────────────── Sélection ─────────────────────────────

    /** Les chunks choisis au compas : les envoyer aux admins, en retirer, tout vider. */
    public static final class SelectionScreen extends Screen {

        public SelectionScreen(XSMPPlugin plugin, Player viewer) {
            super(plugin, viewer);
        }

        @Override
        protected String title() {
            return GOLD + "<bold>✦ Bornage";
        }

        @Override
        protected Screen back() {
            return new ClaimMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            ClaimManager claims = plugin.claims();
            UUID id = viewer.getUniqueId();
            String owner = claims.ownerOf(viewer);
            String tag = claims.ownerTag(owner);
            if (!claims.isSurveyor(id, owner)) {
                text("<gray>Seul un joueur qui a accompli le " + GOLD + "rituel de l'Étoile</#ffd27f> <gray>pour " + tag + " <gray>peut borner son territoire.");
                return;
            }
            ClaimManager.Selection sel = claims.selection(id);
            int n = sel == null ? 0 : sel.size();
            boolean admin = viewer.hasPermission(fr.slipers.xsmp.Perms.ADMIN);
            int cost = admin ? 0 : n * claims.chunkCost();
            text("<gray>Pour " + tag + " <dark_gray>• <white>" + n + "</white> <gray>chunk" + Text.s(n) + " <dark_gray>• " + (admin ? "<gray>admin : sans limite"
                    : "<gray>coût <white>" + cost + "/" + claims.credits(owner) + "</white> <gray>crédits"));
            if (n == 0) {
                text("", "<gray>Compas en main, fais un <white>clic droit</white> dans chaque", "<gray>chunk à ajouter (encore un clic = retirer).",
                        "<gray>Les bords s'affichent en " + GOLD + "doré</#ffd27f><gray>, ton territoire en " + GREEN + "vert</#7bed9f><gray>.");
                return;
            }
            text("<gray>Monde <white>" + Text.escape(sel.world()) + "</white> <dark_gray>• <gray>chunks : " + chunkList(new ArrayList<>(sel.chunks()), 12));
            if (!claims.requestsOf(owner).isEmpty()) {
                text(GOLD + "⌛ Une demande attend déjà les admins.");
            }
            String problem = claims.checkSubmit(viewer);
            if (problem != null) {
                text("", "<red>✖ " + Text.escape(problem));
            }
            wideButton(Icon.gui("icon/checkmark"), (problem == null ? GREEN : "<gray>") + "<bold>✔ Envoyer aux admins", List.of(
                    "<gray>" + cost + " crédit" + Text.s(cost) + " mis de côté.", "<gray>Si un admin refuse, l'étoile est rendue", "<gray>et le pacte rompu."), () -> {
                String now = claims.checkSubmit(viewer);
                if (now != null) {
                    fail(now);
                    return;
                }
                confirm("Envoyer la demande ?", List.of("<white>" + n + "</white> <gray>chunk" + Text.s(n) + " pour " + tag, "<white>" + cost + "</white> <gray>crédit" + Text.s(cost) + " mis de côté.",
                        "<gray>Un admin va l'examiner : s'il refuse,", "<gray>l'étoile est rendue et le pacte rompu."), GREEN + "<bold>✔ Envoyer", () -> {
                    String error = claims.submitSelection(viewer);
                    if (error != null) {
                        new SelectionScreen(plugin, viewer).fail(error);
                    } else {
                        new ClaimMenu(plugin, viewer).done("Demande envoyée aux admins.");
                    }
                });
            });
            button(Icon.item("arrow"), "<gold>Retirer le dernier", List.of("<gray>Retire le dernier chunk ajouté."), () -> {
                claims.removeLast(id);
                refresh();
            });
            button(Icon.of(Material.LAVA_BUCKET), "<red>Tout vider", () -> confirm("Vider la sélection ?", List.of(n > 1 ? "<gray>Les " + n + " chunks choisis sont oubliés." : "<gray>Le chunk choisi est oublié."),
                    "<red>Tout vider", () -> {
                        claims.clearSelection(id);
                        new SelectionScreen(plugin, viewer).done("Sélection vidée.");
                    }));
        }
    }

    // ───────────────────────────── Suivi ─────────────────────────────

    /** La demande en attente du territoire : détail, avancement, discussion, annulation. */
    public static final class PendingScreen extends Screen {

        public PendingScreen(XSMPPlugin plugin, Player viewer) {
            super(plugin, viewer);
        }

        @Override
        protected String title() {
            return GOLD + "<bold>⌛ Ma demande";
        }

        @Override
        protected Screen back() {
            return new ClaimMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            ClaimManager claims = plugin.claims();
            String owner = claims.ownerOf(viewer);
            List<ClaimManager.Request> list = claims.requestsOf(owner);
            if (list.isEmpty()) {
                text("<gray>Aucune demande en attente.");
                return;
            }
            ClaimManager.Request r = list.getFirst();
            text("<gray>Envoyée par <white>" + Text.escape(r.byName()) + "</white> " + ago(r.at()) + " <dark_gray>• <gray>n° <white>" + r.id(),
                    "<white>" + r.size() + "</white> <gray>chunk" + Text.s(r.size()) + " dans <white>" + Text.escape(r.world()) + "</white> <gray>autour de <white>"
                            + (r.x() * 16 + 8) + ", " + (r.z() * 16 + 8),
                    "<gray>Chunks : " + chunkList(r.chunks(), 12),
                    "<gray>Crédits mis de côté : <white>" + r.credits(),
                    r.ritual() ? GOLD + "✦ Pacte : " + r.stars() + (r.stars() > 1 ? " étoiles</#ffd27f> <gray>(rendues si refus," : " étoile</#ffd27f> <gray>(rendue si refus,") + " il faudra refaire le rituel)" : "");
            List<String> steps = new ArrayList<>();
            steps.add("<gray>Avancement :");
            for (fr.slipers.xsmp.apply.Application.Stage s : fr.slipers.xsmp.apply.Application.Stage.values()) {
                boolean current = s == r.review().stage();
                steps.add((current ? "<white>▶ <" + s.color() + "><bold>" + s.label() + "</bold>" : "<dark_gray>   " + s.label()));
            }
            steps.add("<dark_gray>Tu es prévenu à chaque changement.");
            text(steps.toArray(String[]::new));
            int unread = r.review().unreadByPlayer();
            int total = r.review().messages().size();
            button(Icon.of(Material.WRITABLE_BOOK), unread > 0 ? BLUE + "<bold>✉ Discussion</bold> <white>(" + unread + " nouveau" + (unread > 1 ? "x" : "") + ")"
                            : "<white>✉ Discussion avec les admins" + (total > 0 ? " <gray>(" + total + ")" : ""),
                    List.of("<gray>Poser une question, préciser", "<gray>ta demande, répondre aux admins."), () -> new Discussion(plugin, viewer, "").open());
            if (claims.isSurveyor(viewer.getUniqueId(), owner)) {
                button(Icon.item("barrier"), "<red>Annuler la demande", List.of("<gray>Crédits rendus ; le pacte reste", "<gray>valable pour une autre demande."),
                        () -> confirm("Annuler la demande ?", List.of(r.credits() > 1 ? "<gray>Les " + r.credits() + " crédits sont rendus," : "<gray>Le crédit est rendu,", "<gray>le pacte reste valable."),
                                "<red>Annuler la demande", () -> {
                                    claims.cancel(r, viewer);
                                    new ClaimMenu(plugin, viewer).done("Demande annulée.");
                                }));
            }
        }
    }

    /** La discussion du territoire avec les admins à propos de sa demande en cours. */
    public static final class Discussion extends Screen {
        private static final int SHOWN = 10;
        private final String draft;

        public Discussion(XSMPPlugin plugin, Player viewer, String draft) {
            super(plugin, viewer);
            this.draft = draft == null ? "" : draft;
        }

        @Override
        protected String title() {
            return BLUE + "<bold>✉ Discussion avec les admins";
        }

        @Override
        protected Screen back() {
            return new PendingScreen(plugin, viewer);
        }

        @Override
        protected int columns() {
            return 1;
        }

        @Override
        protected int buttonWidth() {
            return 200;
        }

        @Override
        protected void build() {
            ClaimManager claims = plugin.claims();
            ClaimManager.Request r = claims.pendingOf(viewer);
            if (r == null) {
                text("<gray>Pas de demande de territoire en cours.");
                return;
            }
            ClaimManager.Review v = r.review();
            long readBefore = v.playerReadAt();
            claims.markPlayerRead(r);
            text("<gray>Demande <white>" + r.id() + "</white> <dark_gray>• <white>" + r.size() + "</white> <gray>chunk" + Text.s(r.size()) + " <dark_gray>• " + stage(r));
            List<fr.slipers.xsmp.apply.Application.Message> list = v.messages();
            text("");
            if (list.isEmpty()) {
                text("<gray>Pas encore de message. Tu peux écrire aux admins", "<gray>pour préciser ta demande.");
            }
            if (list.size() > SHOWN) {
                text("<dark_gray>(" + (list.size() - SHOWN) + (list.size() - SHOWN > 1 ? " messages plus anciens)" : " message plus ancien)"));
            }
            for (fr.slipers.xsmp.apply.Application.Message m : list.subList(Math.max(0, list.size() - SHOWN), list.size())) {
                boolean fresh = m.staff() && m.at() > readBefore;
                String who = m.staff() ? BLUE + "<bold>Admin</bold> <dark_gray>(" + Text.escape(m.author()) + ")"
                        : m.author().equalsIgnoreCase(viewer.getName()) ? GREEN + "<bold>Toi</bold>" : GREEN + "<bold>" + Text.escape(m.author()) + "</bold>";
                text(who + " <dark_gray>· " + ago(m.at()) + (fresh ? " <gold>● nouveau" : ""), "<white>" + Text.escape(m.text()), "");
            }
            if (v.playerStreak() >= ClaimManager.MAX_PLAYER_STREAK) {
                text("<gray>Attends la réponse d'un admin pour écrire à nouveau.");
                return;
            }
            textInput("msg", "<gray>Ton message aux admins", draft, ClaimManager.MESSAGE_LENGTH, 3);
            submit(Icon.gui("icon/checkmark"), GREEN + "<bold>✉ Envoyer", view -> {
                String input = view == null ? null : view.getText("msg");
                input = input == null ? "" : input;
                String error = claims.playerMessage(viewer, claims.pendingOf(viewer), input);
                if (error != null) {
                    new Discussion(plugin, viewer, input).fail(error);
                } else {
                    new Discussion(plugin, viewer, "").done("Message envoyé aux admins.");
                }
            });
        }
    }

    // ───────────────────────────── Rituel ─────────────────────────────

    /** Où est l'autel et comment faire le rituel ; le livre. */
    private static final class RitualScreen extends Screen {

        RitualScreen(XSMPPlugin plugin, Player viewer) {
            super(plugin, viewer);
        }

        @Override
        protected String title() {
            return GOLD + "<bold>✦ Le rituel de l'Étoile";
        }

        @Override
        protected Screen back() {
            return new ClaimMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            Ritual ritual = plugin.ritual();
            ClaimManager claims = plugin.claims();
            Location altar = ritual.altarLocation();
            RitualTiers.Offering next = ritual.offering(claims.ownerOf(viewer));
            if (altar == null) {
                text(ritual.pendingState() != null ? "<gray>Un nouvel autel tombe du ciel… Ta boussole pointera vers lui."
                        : "<gray>Il n'y a pas d'autel intact pour l'instant.");
            } else {
                String distance = altar.getWorld() == viewer.getWorld()
                        ? "à <white>" + Math.round(altar.distance(viewer.getLocation())) + "</white> blocs, vers le <white>" + Ritual.cardinal(viewer.getLocation(), altar)
                        + "</white>" : "dans un autre monde";
                text("<gray>Autel intact : " + distance + ".", "<gray>Ta boussole pointe vers lui.");
            }
            text("<dark_gray>Chaque rituel ou passage use l'autel : le 1er le brise (plus", "<dark_gray>d'étoile ; une météorite en fait tomber un autre), le 3e",
                    "<dark_gray>l'épuise (plus de paliers), le 4e le laisse en ruines.");
            List<String> steps = new ArrayList<>();
            steps.add("");
            steps.add(GOLD + "1.</#ffd27f> <gray>Va à " + (next.star() ? "l'autel intact" : "un autel qui entend encore les paliers") + (ritual.nightOnly() ? " <white>de nuit</white>." : "."));
            int step = 2;
            if (ritual.minMembers() > 1) {
                steps.add(GOLD + step++ + ".</#ffd27f> <gray>Viens avec <white>" + (ritual.minMembers() - 1) + "</white> " + (ritual.minMembers() > 2 ? "autres membres" : "autre membre") + " de ta faction (seul si tu joues solo).");
            }
            steps.add(GOLD + step++ + ".</#ffd27f> <gray>Jette <white>" + Text.escape(next.star() ? "1 × " + ClaimManager.itemName(next.item()) : next.label())
                    + "</white> sur la magnétite (" + Ritual.stageLabel(next) + ", <white>+" + next.credits() + "</white> crédit" + (next.credits() > 1 ? "s" : "")
                    + "). À plusieurs, vos offrandes s'additionnent.");
            if (ritual.battle()) {
                steps.add(GOLD + step++ + ".</#ffd27f> <gray>Défendez-la : <white>3 vagues</white> de gardiens, la dernière est <#7fe9ff>L'Arpenteur Spectral</#7fe9ff>. "
                        + "Si vous tombez tous, l'offrande est perdue.");
            }
            steps.add(GOLD + step++ + ".</#ffd27f> <gray>Avec le <white>Compas du Géomètre</white>, choisis tes chunks (<white>" + claims.chunkCost() + "</white> crédit chacun).");
            steps.add(GOLD + step + ".</#ffd27f> <gray>Envoie la demande : un admin l'accepte ou la refuse (offrande rendue).");
            steps.add("<dark_gray>Ensuite, chaque rituel réussi fait passer au palier suivant (offrande plus chère).");
            text(steps);
            if (altar != null) {
                String why = ritual.conditions(viewer);
                text("", why == null ? GREEN + "✔ L'autel t'attend, maintenant." : "<gray>Pour l'instant, l'autel… <white>" + Text.escape(why));
            }
            button(Icon.of(Material.WRITTEN_BOOK), "<white>Traité de l'Arpenteur", List.of("<gray>Le livre qui raconte le rituel.", "", "<yellow>▸ Clic pour le recevoir"), () -> {
                close();
                ritual.giveBook(viewer);
            });
            if (altar != null) {
                button(Icon.of(Material.COMPASS), "<white>Boussole vers l'autel", List.of("<gray>Remet ta boussole sur l'autel."), () -> {
                    ritual.applyCompass(viewer);
                    done("Ta boussole pointe vers l'autel.");
                });
            }
        }
    }
}
