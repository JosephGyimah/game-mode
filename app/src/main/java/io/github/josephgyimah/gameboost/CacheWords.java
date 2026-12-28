package io.github.josephgyimah.gameboost;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The words the cache cleaner looks for, and the words it must never tap. Plain Java,
 * so it's unit-tested on the computer.
 *
 * Next to "Clear cache" every phone has a button that wipes the app's data for good
 * (logins, saves, settings): "Clear storage", "Clear data", "Delete data" and so on.
 * Anything that contains one of the DANGER words is never tapped, whatever else it says.
 */
final class CacheWords {
    private CacheWords() {
    }

    /** Lower case, matched anywhere in the text. */
    static final String[] DANGER = {
            "clear storage", "clear data", "clear all data", "clear user data", "delete data",
            "delete all data", "erase", "wipe", "reset", "manage space", "manage storage",
            "uninstall", "remove data", "clear app data", "delete app data",
            "清除数据", "清除全部数据", "清除所有数据", "删除数据", "删除所有数据", "清空数据",
            "清除存储", "清除存储空间", "清除应用数据", "卸载", "清除資料", "刪除資料"
    };

    /** The "Clear cache" button, in your phone's words first. */
    static String[] cacheButton(String phoneWord) {
        return words(phoneWord, "Clear cache", "Delete cache", "Clean cache", "Empty cache",
                "清除缓存", "清空缓存", "删除缓存", "清除快取");
    }

    /** The entry on App info that opens the app's storage page. */
    static String[] storageEntry(String phoneWord) {
        return words(phoneWord, "Storage & cache", "Storage and cache", "Storage", "Storage usage",
                "存储", "存储占用", "存储空间", "儲存空間");
    }

    /** True if tapping something with this text could wipe an app's data. */
    static boolean dangerous(CharSequence text) {
        return dangerous(text, null);
    }

    /** Same, plus the word your phone's Settings uses for "Clear storage". */
    static boolean dangerous(CharSequence text, String phoneDangerWord) {
        if (text == null) return false;
        String t = text.toString().toLowerCase(Locale.ROOT);
        for (String d : DANGER) if (t.contains(d)) return true;
        return phoneDangerWord != null && !phoneDangerWord.isEmpty()
                && t.contains(phoneDangerWord.toLowerCase(Locale.ROOT));
    }

    /** Does this text talk about the cache (so a pop-up is about clearing the cache)? */
    static boolean aboutCache(CharSequence text) {
        if (text == null) return false;
        String t = text.toString().toLowerCase(Locale.ROOT);
        return t.contains("cache") || t.contains("缓存") || t.contains("快取");
    }

    /**
     * Your phone's word for "Clear storage", or null if it can't be used safely: a word that is
     * also part of a cache button's name (say just "Clear") would block clearing the cache too.
     */
    static String usableDangerWord(String phoneWord, String[] cacheButtons) {
        if (phoneWord == null || phoneWord.trim().length() < 4) return null;
        String d = phoneWord.trim().toLowerCase(Locale.ROOT);
        for (String b : cacheButtons) if (b.toLowerCase(Locale.ROOT).contains(d)) return null;
        return phoneWord.trim();
    }

    /** "Clearing cache 3 of 40" */
    static String progress(int done, int total) {
        return "Clearing cache " + Math.min(done + 1, total) + " of " + total;
    }

    private static String[] words(String first, String... rest) {
        List<String> out = new ArrayList<>();
        if (first != null && !first.isEmpty() && !dangerous(first)) out.add(first);
        for (String r : rest) if (!out.contains(r)) out.add(r);
        return out.toArray(new String[0]);
    }
}
