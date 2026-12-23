package fr.slipers.xsmp.minigame;

import java.util.Random;

/** Du hasard lisse (Perlin) pour les reliefs et les mélanges de blocs : le même à chaque démarrage. */
final class Noise {

    private final int[] p = new int[512];

    Noise(long seed) {
        int[] base = new int[256];
        for (int i = 0; i < 256; i++) {
            base[i] = i;
        }
        Random r = new Random(seed);
        for (int i = 255; i > 0; i--) {
            int j = r.nextInt(i + 1);
            int t = base[i];
            base[i] = base[j];
            base[j] = t;
        }
        for (int i = 0; i < 512; i++) {
            p[i] = base[i & 255];
        }
    }

    private static double fade(double t) {
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    private static double lerp(double t, double a, double b) {
        return a + t * (b - a);
    }

    private static double grad(int h, double x, double y, double z) {
        double u = (h & 8) == 0 ? x : y;
        double v = (h & 12) == 0 ? y : (h & 13) == 12 ? x : z;
        return ((h & 1) == 0 ? u : -u) + ((h & 2) == 0 ? v : -v);
    }

    /** De −1 à 1 (rarement au-delà de 0,8). */
    double at(double x, double y, double z) {
        int xi = (int) Math.floor(x);
        int yi = (int) Math.floor(y);
        int zi = (int) Math.floor(z);
        x -= xi;
        y -= yi;
        z -= zi;
        xi &= 255;
        yi &= 255;
        zi &= 255;
        double u = fade(x);
        double v = fade(y);
        double w = fade(z);
        int a = p[xi] + yi;
        int aa = p[a] + zi;
        int ab = p[a + 1] + zi;
        int b = p[xi + 1] + yi;
        int ba = p[b] + zi;
        int bb = p[b + 1] + zi;
        return lerp(w, lerp(v, lerp(u, grad(p[aa] & 15, x, y, z), grad(p[ba] & 15, x - 1, y, z)), lerp(u, grad(p[ab] & 15, x, y - 1, z), grad(p[bb] & 15, x - 1, y - 1, z))),
                lerp(v, lerp(u, grad(p[aa + 1] & 15, x, y, z - 1), grad(p[ba + 1] & 15, x - 1, y, z - 1)), lerp(u, grad(p[ab + 1] & 15, x, y - 1, z - 1), grad(p[bb + 1] & 15, x - 1, y - 1, z - 1))));
    }

    double at(double x, double z) {
        return at(x, 0.37, z);
    }

    /** Plusieurs couches, de plus en plus fines. */
    double layers(double x, double y, double z, int n) {
        double sum = 0;
        double k = 1;
        double all = 0;
        for (int i = 0; i < n; i++) {
            sum += at(x, y, z) * k;
            all += k;
            k *= 0.5;
            x = x * 2.03 + 17.1;
            y = y * 2.03 + 5.3;
            z = z * 2.03 + 31.7;
        }
        return sum / all;
    }

    double layers(double x, double z, int n) {
        return layers(x, 0.37, z, n);
    }

    /** Une valeur au hasard de 0 à 1 pour ce bloc, toujours la même. */
    static double dot(int x, int y, int z) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        h ^= h >>> 32;
        h *= 0xD6E8FEB86659FD93L;
        h ^= h >>> 32;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    static double smooth(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
