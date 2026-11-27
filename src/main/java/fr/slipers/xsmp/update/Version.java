package fr.slipers.xsmp.update;

import java.util.ArrayList;
import java.util.List;

/**
 * Comparaison de versions "1.2.3" (préfixe "v" accepté, "1.2.3-beta" &lt; "1.2.3").
 */
public final class Version {

    private Version() {
    }

    public static String clean(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.startsWith("v") || v.startsWith("V")) {
            v = v.substring(1);
        }
        return v;
    }

    public static int compare(String a, String b) {
        String ca = clean(a);
        String cb = clean(b);
        String[] sa = ca.split("[-+]", 2);
        String[] sb = cb.split("[-+]", 2);
        List<Integer> na = numbers(sa[0]);
        List<Integer> nb = numbers(sb[0]);
        for (int i = 0; i < Math.max(na.size(), nb.size()); i++) {
            int x = i < na.size() ? na.get(i) : 0;
            int y = i < nb.size() ? nb.get(i) : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        boolean preA = sa.length > 1 && ca.charAt(sa[0].length()) == '-';
        boolean preB = sb.length > 1 && cb.charAt(sb[0].length()) == '-';
        if (preA != preB) {
            return preA ? -1 : 1;
        }
        return 0;
    }

    private static List<Integer> numbers(String core) {
        List<Integer> out = new ArrayList<>();
        for (String part : core.split("\\.")) {
            String digits = part.replaceAll("\\D", "");
            try {
                out.add(digits.isEmpty() ? 0 : Integer.parseInt(digits));
            } catch (NumberFormatException e) {
                out.add(0);
            }
        }
        return out;
    }
}
