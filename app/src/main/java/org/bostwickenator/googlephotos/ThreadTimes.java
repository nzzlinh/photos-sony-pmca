package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Processor time used by each thread of the app since this was created, for the log. */
final class ThreadTimes {
    /** The kernel counts processor time in units of 10 ms. */
    private static final int TICK = 10, SMALLEST = 100;
    private final File process;
    private final long started = System.nanoTime();
    private final Map<String, Long> before = new HashMap<>();
    private long totalBefore;

    ThreadTimes() { this(new File("/proc/self")); }
    ThreadTimes(File process) {
        this.process = process;
        try {
            totalBefore = millis(stat(process));
            for (File thread : threads()) {
                String stat = stat(thread);
                if (stat != null) before.put(thread.getName(), millis(stat));
            }
        } catch (Exception unavailable) { totalBefore = -1; }
    }
    /** "ms= app= name=…", busiest first; "ended" is the share of threads that have finished since, as every sender does. */
    String report() {
        if (totalBefore < 0) return "unavailable";
        try {
            long total = millis(stat(process)) - totalBefore, running = 0;
            final Map<String, Long> used = new HashMap<>();
            for (File thread : threads()) {
                String stat = stat(thread);
                if (stat == null) continue;
                Long earlier = before.get(thread.getName());
                long spent = millis(stat) - (earlier == null ? 0 : earlier);
                String name = stat.substring(stat.indexOf('(') + 1, stat.lastIndexOf(')')).replaceAll("[^A-Za-z0-9.-]+", "-");
                if (used.containsKey(name)) spent += used.get(name);
                used.put(name, spent);
            }
            for (long spent : used.values()) running += spent;
            used.put("ended", Math.max(0, total - running));
            List<String> names = new ArrayList<>(used.keySet());
            Collections.sort(names, new Comparator<String>() {
                @Override public int compare(String one, String other) { return used.get(other).compareTo(used.get(one)); }
            });
            StringBuilder text = new StringBuilder("ms=" + (System.nanoTime() - started) / 1000000 + " app=" + total);
            for (String name : names) if (used.get(name) >= SMALLEST) text.append(' ').append(name).append('=').append(used.get(name));
            return text.toString();
        } catch (Exception unavailable) { return "unavailable"; }
    }
    private File[] threads() {
        File[] threads = new File(process, "task").listFiles();
        return threads == null ? new File[0] : threads;
    }
    /** Null when the thread has just ended. */
    private static String stat(File directory) {
        try {
            RandomAccessFile file = new RandomAccessFile(new File(directory, "stat"), "r");
            try { return file.readLine(); }
            finally { file.close(); }
        } catch (IOException ended) { return null; }
    }
    /** User plus kernel time: the 12th and 13th values after the name, which may itself hold spaces. */
    private static long millis(String stat) {
        String[] values = stat.substring(stat.lastIndexOf(')') + 2).split(" ");
        return (Long.parseLong(values[11]) + Long.parseLong(values[12])) * TICK;
    }
}
