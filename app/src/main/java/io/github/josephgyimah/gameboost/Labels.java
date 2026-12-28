package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Build;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * App names, remembered in one small file. Asking Android for a name opens that app's
 * whole APK, which is by far the slowest and heaviest thing the app list does, so each
 * name is read once and again only after that app is updated. The file is also kept in
 * A to Z order, so the list doesn't need sorting each time. Only the screen writes it.
 */
final class Labels {
    private static final class Item {
        final String label;
        final int apk;      // changes when the app is updated
        int order;

        Item(String label, int apk, int order) {
            this.label = label;
            this.apk = apk;
            this.order = order;
        }
    }

    private final Map<String, Item> items = new HashMap<>();
    /** Button words in your phone's language, as its Settings app writes them. */
    private String forceStop, ok, storage, clearCache, clearData;
    private boolean changed;

    static Labels open(Context c) {
        Labels l = new Labels();
        try (BufferedReader in = new BufferedReader(new FileReader(file(c)))) {
            if (!header().equals(in.readLine())) return l;   // other language or Android version
            String line = in.readLine();
            String[] words = line == null ? new String[0] : line.split("\t", 5);
            if (words.length != 5) return l;
            l.forceStop = words[0];
            l.ok = words[1];
            l.storage = words[2];
            l.clearCache = words[3];
            l.clearData = words[4];
            while ((line = in.readLine()) != null) {
                String[] f = line.split("\t", 3);
                if (f.length == 3) l.items.put(f[0], new Item(f[2], Integer.parseInt(f[1]), l.items.size()));
            }
        } catch (IOException | NumberFormatException e) {
            // First run, or a damaged file: the names are simply read again.
        }
        return l;
    }

    String forceStop(Context c) {
        if (forceStop == null) readButtonWords(c);
        return forceStop;
    }

    String ok(Context c) {
        if (ok == null) readButtonWords(c);
        return ok;
    }

    /** "Storage & cache" on App info. */
    String storage(Context c) {
        if (storage == null) readButtonWords(c);
        return storage;
    }

    /** "Clear cache". */
    String clearCache(Context c) {
        if (clearCache == null) readButtonWords(c);
        return clearCache;
    }

    /** "Clear storage": the button that must never be tapped. */
    String clearData(Context c) {
        if (clearData == null) readButtonWords(c);
        return clearData;
    }

    /** Opens the whole Settings app to read two words (megabytes), so normally only the screen does it. */
    private void readButtonWords(Context c) {
        forceStop = "Force stop";
        ok = "OK";
        storage = "Storage & cache";
        clearCache = "Clear cache";
        clearData = "Clear storage";
        changed = true;
        try {
            Resources r = c.createPackageContext("com.android.settings", 0).getResources();
            forceStop = word(r, "force_stop", forceStop);
            ok = word(r, "dlg_ok", ok);
            storage = word(r, "storage_settings_for_app", storage);
            clearCache = word(r, "clear_cache_btn_text", clearCache);
            clearData = word(r, "clear_user_data_text", clearData);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            // The English words are tried, plus a few other common ones.
        }
    }

    private static String word(Resources r, String name, String fallback) {
        int id = r.getIdentifier(name, "string", "com.android.settings");
        if (id == 0) return fallback;
        String w = clean(r.getString(id));
        return w.isEmpty() ? fallback : w;
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').trim();
    }

    String get(ApplicationInfo ai, PackageManager pm) {
        int apk = String.valueOf(ai.sourceDir).hashCode();
        Item i = items.get(ai.packageName);
        if (i == null || i.apk != apk) {
            i = new Item(clean(String.valueOf(ai.loadLabel(pm))), apk, 0);
            items.put(ai.packageName, i);
            changed = true;
        }
        return i.label;
    }

    /** The remembered name, or null. Never opens the app's APK. */
    String known(ApplicationInfo ai) {
        Item i = items.get(ai.packageName);
        return i == null || i.apk != String.valueOf(ai.sourceDir).hashCode() ? null : i.label;
    }

    /** Place in the A to Z order. Call finish() first. */
    int order(String pkg) {
        Item i = items.get(pkg);
        return i == null ? Integer.MAX_VALUE : i.order;
    }

    /** Sorts and saves, only if a name was added or changed. */
    void finish(Context c, List<ApplicationInfo> installed) {
        if (forceStop == null) readButtonWords(c);
        if (!changed) return;
        changed = false;
        Set<String> there = new HashSet<>();
        for (ApplicationInfo ai : installed) there.add(ai.packageName);
        items.keySet().retainAll(there);     // forget uninstalled apps
        List<Map.Entry<String, Item>> all = new ArrayList<>(items.entrySet());
        Collator col = Collator.getInstance();
        all.sort((a, b) -> col.compare(a.getValue().label, b.getValue().label));
        int n = 0;
        for (Map.Entry<String, Item> e : all) e.getValue().order = n++;
        File tmp = new File(c.getFilesDir(), "labels.tmp");
        try (BufferedWriter out = new BufferedWriter(new FileWriter(tmp))) {
            out.write(header() + '\n' + forceStop + '\t' + ok + '\t' + storage + '\t' + clearCache + '\t'
                    + clearData + '\n');
            for (Map.Entry<String, Item> e : all) {
                Item i = e.getValue();
                out.write(e.getKey() + '\t' + i.apk + '\t' + i.label + '\n');
            }
        } catch (IOException e) {
            return;
        }
        // Swapped in one go, so the background part never reads half a file.
        if (!tmp.renameTo(file(c))) tmp.delete();
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "labels");
    }

    private static String header() {
        return "3 " + Locale.getDefault().toLanguageTag() + ' ' + Build.TIME;
    }
}
