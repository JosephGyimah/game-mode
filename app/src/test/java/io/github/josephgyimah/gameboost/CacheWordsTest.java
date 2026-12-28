package io.github.josephgyimah.gameboost;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CacheWordsTest {

    @Test
    public void everyWayOfSayingWipeDataIsDangerous() {
        String[] wipe = {"Clear storage", "CLEAR STORAGE", "Clear data", "Clear Data", "Clear all data",
                "Delete data", "Delete all data", "Erase", "Manage space", "Manage storage", "Reset app",
                "Uninstall", "Clear app data", "清除数据", "清除全部数据", "删除数据", "清空数据", "清除存储空间",
                "Clear storage\nApp data, accounts", "Clear data and cache"};
        for (String w : wipe) assertTrue(w, CacheWords.dangerous(w));
    }

    @Test
    public void clearingTheCacheIsNotDangerous() {
        for (String w : CacheWords.cacheButton(null)) assertFalse(w, CacheWords.dangerous(w));
        assertFalse(CacheWords.dangerous("Storage & cache"));
        assertFalse(CacheWords.dangerous("2.19 MB used in internal storage"));
        assertFalse(CacheWords.dangerous("Clear cache?"));
        assertFalse(CacheWords.dangerous(null));
    }

    @Test
    public void thePhonesOwnWipeWordIsDangerousToo() {
        assertTrue(CacheWords.dangerous("Effacer l'espace de stockage", "Effacer l'espace de stockage"));
        assertFalse(CacheWords.dangerous("Vider le cache", "Effacer l'espace de stockage"));
    }

    @Test
    public void aWipeWordIsNeverUsedAsTheCacheButton() {
        // If the phone's Settings ever named the cache button with a wipe word, it is dropped.
        String[] w = CacheWords.cacheButton("Clear storage");
        assertEquals("Clear cache", w[0]);
        for (String s : w) assertFalse(s, CacheWords.dangerous(s));
    }

    @Test
    public void phoneWordComesFirst() {
        assertEquals("Vider le cache", CacheWords.cacheButton("Vider le cache")[0]);
        assertEquals("Stockage et cache", CacheWords.storageEntry("Stockage et cache")[0]);
        assertArrayEquals(CacheWords.cacheButton(null), CacheWords.cacheButton(""));
    }

    @Test
    public void popUpsAboutTheCache() {
        assertTrue(CacheWords.aboutCache("Clear cache?"));
        assertTrue(CacheWords.aboutCache("清除缓存？"));
        assertFalse(CacheWords.aboutCache("Force stop?"));
    }

    @Test
    public void aShortOrOverlappingPhoneWipeWordIsIgnored() {
        String[] buttons = CacheWords.cacheButton(null);
        assertEquals(null, CacheWords.usableDangerWord("Clear", buttons));
        assertEquals(null, CacheWords.usableDangerWord("", buttons));
        assertEquals("Clear storage", CacheWords.usableDangerWord("Clear storage", buttons));
        assertEquals("清除数据", CacheWords.usableDangerWord("清除数据", buttons));
    }

    @Test
    public void progressLine() {
        assertEquals("Clearing cache 1 of 40", CacheWords.progress(0, 40));
        assertEquals("Clearing cache 40 of 40", CacheWords.progress(45, 40));
    }
}
