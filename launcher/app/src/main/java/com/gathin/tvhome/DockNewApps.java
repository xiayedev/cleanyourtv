package com.gathin.tvhome;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tracks launchable packages installed after Home first ran, so a newly installed app takes a
 * dock slot automatically (ahead of theme dock_apps) instead of landing only in the grid.
 * Persisted in CE private storage; the first run seeds the current package set and reports none.
 */
final class DockNewApps {
    private static final String TAG = "TvHome.DockNewApps";
    private static final String KNOWN = "dock_known_apps.txt";
    private static final String FRESH = "dock_new_apps.txt";
    private static final int MAX = 100;

    private DockNewApps() {
    }

    static List<String> detect(Context context, Set<String> launchable) {
        try {
            File knownFile = new File(context.getFilesDir(), KNOWN);
            File freshFile = new File(context.getFilesDir(), FRESH);
            Set<String> known = read(knownFile);
            if (!knownFile.exists()) {
                // First run on this build: seed everything already installed, do not flood the dock.
                write(knownFile, launchable);
                write(freshFile, Collections.emptySet());
                return Collections.emptyList();
            }
            Set<String> knownSet = new LinkedHashSet<>(known);
            List<String> fresh = new ArrayList<>();
            for (String pkg : launchable) {
                if (!knownSet.contains(pkg)) {
                    fresh.add(pkg);
                    knownSet.add(pkg);
                }
            }
            write(knownFile, knownSet);
            if (!fresh.isEmpty()) {
                Set<String> saved = read(freshFile);
                saved.addAll(fresh);
                write(freshFile, saved);
                Collections.sort(fresh);
                return fresh;
            }
            return readSorted(freshFile);
        } catch (Exception failure) {
            Log.w(TAG, "Could not track new apps: " + failure);
            return Collections.emptyList();
        }
    }

    private static Set<String> read(File file) throws Exception {
        Set<String> result = new LinkedHashSet<>();
        if (!file.isFile()) return result;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")) result.add(line);
                if (result.size() >= MAX) break;
            }
        }
        return result;
    }

    private static List<String> readSorted(File file) throws Exception {
        List<String> list = new ArrayList<>(read(file));
        Collections.sort(list);
        return list;
    }

    private static void write(File file, Set<String> values) throws Exception {
        StringBuilder text = new StringBuilder();
        int n = 0;
        for (String value : values) {
            if (n++ >= MAX) break;
            text.append(value).append('\n');
        }
        FileOutputStream stream = new FileOutputStream(file, false);
        try {
            stream.write(text.toString().getBytes(StandardCharsets.UTF_8));
        } finally {
            stream.close();
        }
    }
}
