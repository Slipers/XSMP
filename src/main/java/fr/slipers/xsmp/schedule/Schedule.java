package fr.slipers.xsmp.schedule;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Planning hebdomadaire : liste de créneaux d'ouverture + table minute par minute (précalculée).
 */
public final class Schedule {

    public static final int MAX_WINDOWS = 21;

    private final List<OpenWindow> windows = new ArrayList<>();
    private volatile boolean[] open = new boolean[WeekTime.MINUTES_PER_WEEK];

    public synchronized List<OpenWindow> windows() {
        return List.copyOf(windows);
    }

    public synchronized int size() {
        return windows.size();
    }

    public synchronized void setAll(Collection<OpenWindow> list) {
        windows.clear();
        windows.addAll(list);
        rebuild();
    }

    public synchronized void add(OpenWindow window) {
        windows.add(window);
        rebuild();
    }

    public synchronized void set(int index, OpenWindow window) {
        if (index >= 0 && index < windows.size()) {
            windows.set(index, window);
            rebuild();
        }
    }

    public synchronized void remove(int index) {
        if (index >= 0 && index < windows.size()) {
            windows.remove(index);
            rebuild();
        }
    }

    private void rebuild() {
        boolean[] table = new boolean[WeekTime.MINUTES_PER_WEEK];
        for (OpenWindow w : windows) {
            if (!w.isValid()) {
                continue;
            }
            int s = w.start().minuteOfWeek();
            int len = w.durationMinutes();
            for (int i = 0; i < len; i++) {
                table[(s + i) % WeekTime.MINUTES_PER_WEEK] = true;
            }
        }
        open = table;
    }

    public boolean isOpenAt(int minuteOfWeek) {
        return open[Math.floorMod(minuteOfWeek, WeekTime.MINUTES_PER_WEEK)];
    }

    /**
     * Nombre de minutes (≥ 1) entre {@code fromMinute} et la prochaine minute dont l'état vaut {@code wantOpen}.
     *
     * @return -1 si cet état n'arrive jamais dans la semaine
     */
    public int minutesUntil(int fromMinute, boolean wantOpen) {
        boolean[] table = open;
        for (int k = 1; k <= WeekTime.MINUTES_PER_WEEK; k++) {
            if (table[Math.floorMod(fromMinute + k, WeekTime.MINUTES_PER_WEEK)] == wantOpen) {
                return k;
            }
        }
        return -1;
    }

    /** Plages d'ouverture d'une journée : ["12:00 → 24:00"]. */
    public List<String> daySegments(DayOfWeek day) {
        boolean[] table = open;
        int base = (day.getValue() - 1) * WeekTime.MINUTES_PER_DAY;
        List<String> out = new ArrayList<>();
        int start = -1;
        for (int m = 0; m <= WeekTime.MINUTES_PER_DAY; m++) {
            boolean isOpen = m < WeekTime.MINUTES_PER_DAY && table[base + m];
            if (isOpen && start < 0) {
                start = m;
            } else if (!isOpen && start >= 0) {
                out.add(hhmm(start) + " → " + hhmm(m));
                start = -1;
            }
        }
        return out;
    }

    public int openMinutes(DayOfWeek day) {
        boolean[] table = open;
        int base = (day.getValue() - 1) * WeekTime.MINUTES_PER_DAY;
        int count = 0;
        for (int m = 0; m < WeekTime.MINUTES_PER_DAY; m++) {
            if (table[base + m]) {
                count++;
            }
        }
        return count;
    }

    private static String hhmm(int minutes) {
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }
}
