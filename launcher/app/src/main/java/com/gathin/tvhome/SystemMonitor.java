package com.gathin.tvhome;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One-line status strip under the clock: RAM used/total, SoC temperature, CPU load and recent/background app
 * count, plus the shared source of recently active apps for the RunningAppsActivity task manager.
 */
final class SystemMonitor {
    /** Apps that must never be stopped from the task manager (casting, input, desktop, core system). */
    static final Set<String> PROTECTED = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "com.gathin.tvhome",
            "com.ecloud.eshare.server", "com.ecloud.eairplay", "com.eshare.miracast",
            "com.ms.weshare", "com.hisense.pcm.share", "com.android.wechathci",
            "com.jamdeo.tv.mediacenter", "com.jamdeo.tv.livetv", "com.jamdeo.tv.service",
            "com.hisense.tv.inputs", "com.hisense.tv.tiletransition", "com.hisense.tv.baseservice",
            "com.hisense.bluetoothpair", "com.hisense.welcomeboard", "com.hisense.allapp",
            "com.hisense.vidaaassistant", "com.sohu.inputmethod.sogou.tv",
            "com.droidlogic", "com.droidlogic.imageplayer", "com.droidlogic.wifion",
            "com.vt.factory", "com.hisense.aiot")));

    private static final long ACTIVE_WINDOW_MS = 30L * 60_000L;
    /** Packages stopped from the task manager in this process, with the stop timestamp. */
    private static final Map<String, Long> STOPPED = new HashMap<>();

    private SystemMonitor() { }

    static void markStopped(String pkg, long at) {
        synchronized (STOPPED) { STOPPED.put(pkg, at); }
    }

    static void markStoppedAll(List<String> pkgs, long at) {
        synchronized (STOPPED) {
            for (String pkg : pkgs) STOPPED.put(pkg, at);
        }
    }

    static String format(Context ctx) {
        long totalKb = 0, availKb = 0;
        float tempC = -1f, load1 = -1f;

        String[] lines = readLines("/proc/meminfo");
        if (lines != null) {
            for (String line : lines) {
                if (line.startsWith("MemTotal:")) totalKb = parseKb(line);
                else if (line.startsWith("MemAvailable:")) availKb = parseKb(line);
                else if (line.startsWith("MemFree:") && availKb == 0) availKb = parseKb(line);
            }
        }
        tempC = readTemperature();
        String loadavg = readFirstLine("/proc/loadavg");
        if (loadavg != null) {
            try {
                load1 = Float.parseFloat(loadavg.trim().split("\\s+")[0]);
            } catch (Exception ignored) { }
        }

        StringBuilder sb = new StringBuilder();
        if (totalKb > 0 && availKb > 0) {
            double totalGb = totalKb / (1024.0 * 1024.0);
            double usedGb = Math.max(0.0, (totalKb - availKb) / (1024.0 * 1024.0));
            sb.append(String.format(Locale.US, "RAM %.1f/%.1f GB", usedGb, totalGb));
        }
        if (tempC > 0) sep(sb).append(String.format(Locale.US, "%.0f°C", tempC));
        if (load1 >= 0) {
            int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
            int pct = Math.min(100, Math.round(load1 * 100f / cores));
            sep(sb).append("CPU ").append(pct).append('%');
        }
        if (hasUsageAccess(ctx)) sep(sb).append("后台 ").append(recentApps(ctx).size()).append(" 个");
        return sb.toString();
    }

    private static StringBuilder sep(StringBuilder sb) {
        return sb.length() == 0 ? sb : sb.append("  ·  ");
    }

    static boolean hasUsageAccess(Context ctx) {
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return false;
        try {
            long now = System.currentTimeMillis();
            List<UsageStats> probe = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 3600_000L, now);
            return probe != null && !probe.isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /** Packages used within the last 30 minutes, newest first, excluding system/protected apps. */
    static List<String> recentApps(Context ctx) {
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return Collections.emptyList();
        long now = System.currentTimeMillis();
        List<UsageStats> stats;
        try {
            stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 24L * 3600_000L, now);
        } catch (Exception e) {
            return Collections.emptyList();
        }
        if (stats == null) return Collections.emptyList();
        long cutoff = now - ACTIVE_WINDOW_MS;
        Map<String, Long> last = new HashMap<>();
        for (UsageStats s : stats) {
            long t = s.getLastTimeUsed();
            if (t <= 0 || t < cutoff) continue;
            String pkg = s.getPackageName();
            if (pkg == null || pkg.indexOf('.') < 0 || PROTECTED.contains(pkg) || isSystem(pkg)) continue;
            Long stopped;
            synchronized (STOPPED) { stopped = STOPPED.get(pkg); }
            if (stopped != null && t <= stopped) continue;
            Long prev = last.get(pkg);
            if (prev == null || t > prev) last.put(pkg, t);
        }
        List<Map.Entry<String, Long>> entries = new ArrayList<>(last.entrySet());
        Collections.sort(entries, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : entries) out.add(e.getKey());
        return out;
    }

    /** Last foreground time of a package in milliseconds, or 0 when unknown. */
    static long lastUsed(Context ctx, String pkg) {
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return 0;
        try {
            long now = System.currentTimeMillis();
            List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 24L * 3600_000L, now);
            if (stats == null) return 0;
            long best = 0;
            for (UsageStats s : stats) {
                if (pkg.equals(s.getPackageName()) && s.getLastTimeUsed() > best) best = s.getLastTimeUsed();
            }
            return best;
        } catch (Exception e) {
            return 0;
        }
    }

    static boolean isSystem(String pkg) {
        return pkg.startsWith("android") || pkg.startsWith("com.android.")
                || pkg.startsWith("com.google.android.") || pkg.startsWith("vendor.")
                || pkg.startsWith("system");
    }

    private static long parseKb(String line) {
        try {
            String[] parts = line.trim().split("\\s+");
            return parts.length >= 2 ? Long.parseLong(parts[1]) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String readFirstLine(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(path), 512);
            return r.readLine();
        } catch (Exception ignored) {
            return null;
        } finally {
            if (r != null) try { r.close(); } catch (Exception ignored) { }
        }
    }

    private static String[] readLines(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(path), 2048);
            java.util.ArrayList<String> out = new java.util.ArrayList<>();
            String line;
            while ((line = r.readLine()) != null) out.add(line);
            return out.toArray(new String[0]);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (r != null) try { r.close(); } catch (Exception ignored) { }
        }
    }

    /** SoC temperature in Celsius; prefers soc_thermal, then top_thermal, then the first valid zone. */
    private static float readTemperature() {
        File dir = new File("/sys/class/thermal");
        File[] zones = dir.listFiles();
        if (zones == null) return -1f;
        float fallback = -1f;
        for (File zone : zones) {
            String name = zone.getName();
            if (!name.startsWith("thermal_zone")) continue;
            String type = readFirstLine(new File(zone, "type").getPath());
            String raw = readFirstLine(new File(zone, "temp").getPath());
            if (raw == null) continue;
            float c;
            try {
                long v = Long.parseLong(raw.trim());
                c = Math.abs(v) > 10000 ? v / 1000f : v;
            } catch (Exception e) {
                continue;
            }
            if (type != null && type.contains("soc")) return c;
            if (type != null && type.contains("top")) fallback = c;
            else if (fallback < 0) fallback = c;
        }
        return fallback;
    }
}
