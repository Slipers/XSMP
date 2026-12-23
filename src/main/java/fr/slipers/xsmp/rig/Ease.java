package fr.slipers.xsmp.rig;

/** Petites courbes pour les animations. */
public final class Ease {

    private Ease() {
    }

    /** Valeur au temps {@code t} entre des images clés {@code t0, v0, t1, v1, …}, départs et arrivées en douceur. */
    public static double key(double t, double... keys) {
        if (t <= keys[0]) {
            return keys[1];
        }
        for (int i = 2; i < keys.length; i += 2) {
            if (t < keys[i]) {
                double k = (t - keys[i - 2]) / (keys[i] - keys[i - 2]);
                k = k * k * (3 - 2 * k);
                return keys[i - 1] + (keys[i + 1] - keys[i - 1]) * k;
            }
        }
        return keys[keys.length - 1];
    }

    /** Pareil, mais accéléré vers la fin de chaque morceau (un coup qui part). */
    public static double hit(double t, double... keys) {
        if (t <= keys[0]) {
            return keys[1];
        }
        for (int i = 2; i < keys.length; i += 2) {
            if (t < keys[i]) {
                double k = (t - keys[i - 2]) / (keys[i] - keys[i - 2]);
                return keys[i - 1] + (keys[i + 1] - keys[i - 1]) * k * k;
            }
        }
        return keys[keys.length - 1];
    }

    public static double sin(double turns) {
        return Math.sin(turns * Math.PI * 2);
    }

    public static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
