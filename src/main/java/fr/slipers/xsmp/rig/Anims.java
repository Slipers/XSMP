package fr.slipers.xsmp.rig;

import java.util.Map;

import static java.util.Map.entry;

/** L'animation de chaque modèle, par son nom. */
public final class Anims {

    private static final Map<String, Frame.Animator> ALL = Map.ofEntries(
            entry("arpenteur", ArpenteurAnim::pose),
            entry("eclat", MobAnims::eclat), entry("tailleur", MobAnims::tailleur), entry("geode", MobAnims::geode),
            entry("fossoyeur", MobAnims::fossoyeur), entry("scribe", MobAnims::scribe), entry("limier", MobAnims::limier),
            entry("scarabee", MobAnims::scarabee), entry("automate", MobAnims::automate), entry("vigie", MobAnims::vigie),
            entry("pet_arpenteur", PetAnims::arpenteur), entry("pet_renard", PetAnims::renard), entry("pet_chouette", PetAnims::chouette),
            entry("pet_dragonnet", PetAnims::dragonnet), entry("pet_golem", PetAnims::golem),
            entry("joueur", EmoteAnims::pose), entry("joueur_fin", EmoteAnims::pose));

    private Anims() {
    }

    public static Frame.Animator of(String model) {
        return ALL.getOrDefault(model, (p, f) -> {
        });
    }
}
