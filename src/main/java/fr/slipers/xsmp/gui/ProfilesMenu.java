package fr.slipers.xsmp.gui;

import fr.slipers.xsmp.Perms;
import fr.slipers.xsmp.XSMPPlugin;
import fr.slipers.xsmp.profile.ProfileManager;
import fr.slipers.xsmp.profile.ProfileManager.Profile;
import fr.slipers.xsmp.profile.ProfileState;
import fr.slipers.xsmp.util.Durations;
import fr.slipers.xsmp.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Menu vanilla des profils d'inventaire (/profile) : changer, créer, sauvegarder, renommer, supprimer. */
public final class ProfilesMenu extends Screen {

    private static final String GREEN = "#7bed9f";

    public ProfilesMenu(XSMPPlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    private ProfileManager profiles() {
        return plugin.profiles();
    }

    @Override
    protected String title() {
        return "<" + GREEN + "><bold>Profils d'inventaire";
    }

    @Override
    protected Screen back() {
        return viewer.hasPermission(Perms.ADMIN) ? new MainMenu(plugin, viewer) : null;
    }

    @Override
    protected void build() {
        ProfileManager pm = profiles();
        text("<gray>Profil actif : <" + GREEN + ">" + Text.escape(pm.activeName(viewer)),
                "<dark_gray>Changer de profil sauvegarde d'abord celui en cours :",
                "<dark_gray>tu ne perds rien. Raccourci : <gray>/profile <nom>");
        List<Profile> list = pm.profiles(viewer);
        for (Profile pr : list) {
            boolean active = pm.isActive(viewer, pr);
            List<String> tip = new ArrayList<>(details(pr, active));
            tip.add("");
            tip.add(active ? "<yellow>▸ Clic : sauvegarder, renommer..." : "<yellow>▸ Clic : utiliser, renommer, supprimer...");
            button(Icon.of(pr.icon()), (active ? "<" + GREEN + ">" : "<white>") + Text.escape(pr.name()) + (active ? " <dark_gray>• actif" : ""),
                    tip, () -> new ProfileScreen(pr.id()).open());
        }
        if (list.size() < pm.max()) {
            button(Icon.of(Material.WRITABLE_BOOK), "<" + GREEN + ">＋ Nouveau profil", List.of(
                    "<gray>Crée un profil vide ou une copie de", "<gray>ton inventaire actuel.",
                    "<dark_gray>" + list.size() + " / " + pm.max() + " profils"), () -> new CreateScreen(null, "", false).open());
        }
        button(Icon.of(Material.ENDER_CHEST), "<white>Sauvegarder", List.of(
                "<gray>Range ton état actuel dans le profil", "<gray>« " + Text.escape(pm.activeName(viewer)) + " » (c'est aussi fait",
                "<gray>automatiquement quand tu changes).", "", "<yellow>▸ Clic pour sauvegarder"), () -> {
            String error = pm.save(viewer);
            if (error != null) {
                fail(error);
            } else {
                done("Profil « " + Text.escape(pm.activeName(viewer)) + " » sauvegardé.");
            }
        });
        toggle(Icon.of(Material.ENDER_PEARL), "<white>Téléportation", pm.teleport(viewer), List.of(
                "<gray>En changeant de profil, te téléporter", "<gray>là où tu étais avec ce profil.",
                "<dark_gray>Coupé : tu restes où tu es."), value -> pm.setTeleport(viewer, value));
    }

    private static List<String> details(Profile pr, boolean active) {
        List<String> lines = new ArrayList<>();
        lines.add("<" + GREEN + "><bold>" + Text.escape(pr.name()) + (active ? " <reset><dark_gray>(actif)" : ""));
        ProfileState s = pr.state();
        if (active) {
            lines.add("<gray>C'est le profil que tu utilises.");
            if (pr.saved() > 0) {
                lines.add("<dark_gray>Dernière sauvegarde : il y a " + Durations.formatLong(Math.max(1, (System.currentTimeMillis() - pr.saved()) / 1000)));
            }
            return lines;
        }
        if (s == null) {
            lines.add("<gray>Profil vide.");
            return lines;
        }
        lines.add("<dark_gray>• <gray>Objets : <white>" + s.itemCount() + " <dark_gray>• <gray>Niveau : <white>" + s.level());
        lines.add("<dark_gray>• <gray>Mode de jeu : <white>" + mode(s));
        if (s.worldName() != null) {
            lines.add("<dark_gray>• <gray>Monde : <white>" + Text.escape(s.worldName()));
        }
        if (pr.saved() > 0) {
            lines.add("<dark_gray>Sauvegardé il y a " + Durations.formatLong(Math.max(1, (System.currentTimeMillis() - pr.saved()) / 1000)));
        }
        return lines;
    }

    private static String mode(ProfileState s) {
        return switch (s.gameMode()) {
            case SURVIVAL -> "Survie";
            case CREATIVE -> "Créatif";
            case ADVENTURE -> "Aventure";
            case SPECTATOR -> "Spectateur";
        };
    }

    // ───────────────────────────── Un profil ─────────────────────────────

    private final class ProfileScreen extends Screen {
        private final String id;

        ProfileScreen(String id) {
            super(ProfilesMenu.this.plugin, ProfilesMenu.this.viewer);
            this.id = id;
        }

        private Profile profile() {
            return profiles().find(viewer, id);
        }

        @Override
        protected String title() {
            Profile pr = profile();
            return "<" + GREEN + "><bold>Profil : " + (pr == null ? "?" : Text.escape(pr.name()));
        }

        @Override
        protected Screen back() {
            return new ProfilesMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            ProfileManager pm = profiles();
            Profile pr = profile();
            if (pr == null) {
                text("<red>Ce profil n'existe plus.");
                return;
            }
            boolean active = pm.isActive(viewer, pr);
            text(details(pr, active));
            if (!active) {
                button(Icon.gui("icon/checkmark"), "<" + GREEN + ">Utiliser ce profil", List.of(
                        "<gray>Sauvegarde « " + Text.escape(pm.activeName(viewer)) + " » puis charge", "<gray>« " + Text.escape(pr.name()) + " ».",
                        pm.teleport(viewer) ? "<dark_gray>Téléportation à sa position : oui" : "<dark_gray>Téléportation à sa position : non"), () -> {
                    String error = pm.switchTo(viewer, pr);
                    if (error != null) {
                        fail(error);
                    } else {
                        close();
                    }
                });
            } else {
                button(Icon.of(Material.ENDER_CHEST), "<white>Sauvegarder maintenant", () -> {
                    String error = pm.save(viewer);
                    if (error != null) {
                        fail(error);
                    } else {
                        done("Profil sauvegardé.");
                    }
                });
            }
            button(Icon.of(Material.NAME_TAG), "<white>Renommer", () -> askText("Renommer le profil",
                    List.of("<gray>Nouveau nom pour « " + Text.escape(pr.name()) + " » :"), pr.name(), ProfileManager.NAME_MAX, 1,
                    input -> pm.rename(viewer, pr, input)));
            Material held = viewer.getInventory().getItemInMainHand().getType();
            button(Icon.of(held.isAir() ? Material.ITEM_FRAME : held), "<white>Changer l'icône", List.of(
                    "<gray>Prends un objet en main : il devient", "<gray>l'icône du profil.",
                    held.isAir() ? "<red>Tu n'as rien en main." : "<gray>En main : <white>" + held.getKey().getKey().replace('_', ' ').toLowerCase(Locale.ROOT)), () -> {
                String error = pm.setIcon(viewer, pr, viewer.getInventory().getItemInMainHand().getType());
                if (error != null) {
                    fail(error);
                } else {
                    done("Icône changée.");
                }
            });
            if (!active) {
                button(Icon.item("barrier"), "<red>Supprimer", List.of("<gray>Supprime ce profil et tout ce qu'il", "<gray>contient (inventaire, Ender...)."),
                        () -> confirm("Supprimer « " + Text.escape(pr.name()) + " » ?", List.of(
                                "<gray>Le profil <white>" + Text.escape(pr.name()) + "</white> et son contenu (inventaire,",
                                "<gray>coffre de l'Ender, XP...) seront <red>définitivement</red> supprimés."), "<red>Supprimer", () -> {
                            String error = pm.delete(viewer, pr);
                            ProfilesMenu menu = new ProfilesMenu(plugin, viewer);
                            if (error != null) {
                                menu.fail(error);
                            } else {
                                menu.done("Profil supprimé.");
                            }
                        }));
            }
        }
    }

    // ───────────────────────────── Nouveau profil ─────────────────────────────

    private final class CreateScreen extends Screen {
        private final String error;
        private final String name;
        private final boolean copy;

        CreateScreen(String error, String name, boolean copy) {
            super(ProfilesMenu.this.plugin, ProfilesMenu.this.viewer);
            this.error = error;
            this.name = name;
            this.copy = copy;
        }

        @Override
        protected String title() {
            return "<" + GREEN + "><bold>Nouveau profil";
        }

        @Override
        protected Screen back() {
            return new ProfilesMenu(plugin, viewer);
        }

        @Override
        protected void build() {
            text("<gray>Un profil vide démarre sans rien (vie et faim", "<gray>pleines). Une copie reprend ton inventaire,",
                    "<gray>ton Ender, ton XP et ta position actuels.");
            if (error != null) {
                text("", "<red>✖ " + Text.escape(error));
            }
            textInput("name", "<gray>Nom du profil", name, ProfileManager.NAME_MAX, 1);
            boolInput("copy", "<gray>Copier mon état actuel", copy);
            submit(Icon.gui("icon/checkmark"), "<" + GREEN + ">Créer", view -> {
                String n = view == null ? "" : view.getText("name");
                Boolean c = view == null ? null : view.getBoolean("copy");
                boolean doCopy = c != null && c;
                Material held = viewer.getInventory().getItemInMainHand().getType();
                String problem = profiles().create(viewer, n, doCopy, held.isAir() ? null : held);
                if (problem != null) {
                    playError();
                    new CreateScreen(problem, n == null ? "" : n, doCopy).open();
                } else {
                    ProfilesMenu menu = new ProfilesMenu(plugin, viewer);
                    menu.done("Profil « " + Text.escape(n.strip()) + " » créé. <gray>Clique dessus pour l'utiliser.");
                }
            });
        }
    }
}
