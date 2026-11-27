package fr.slipers.xsmp.schedule;

public enum AccessMode {
    /** Suit le planning : ouvert pendant les créneaux, fermé (whitelist) en dehors. */
    AUTO("Planning automatique", "yellow"),
    /** Toujours ouvert à tous (planning ignoré). */
    OPEN("Toujours ouvert", "green"),
    /** Fermé : whitelist uniquement (planning ignoré). */
    CLOSED("Fermé (whitelist)", "red");

    private final String label;
    private final String color;

    AccessMode(String label, String color) {
        this.label = label;
        this.color = color;
    }

    public String label() {
        return label;
    }

    public String color() {
        return color;
    }

    public AccessMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public AccessMode previous() {
        return values()[(ordinal() + values().length - 1) % values().length];
    }
}
